package com.nextgentool.nudgy.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.GroupPendingWriteStore
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.GroupResult
import com.nextgentool.nudgy.work.GroupPollWorker
import android.content.Intent
import android.provider.Settings
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import android.accounts.AccountManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Step 2-2 — the outcome of a display-name edit.
 *
 * [Failed] covers every failure including the recent-login case
 * (Firebase throws FirebaseAuthRecentLoginRequiredException when
 * the sign-in is too old — the message tells the user to sign in
 * again; there is no automatic re-auth). The message is already
 * user-facing (resolved here, where a Context exists) — the
 * ViewModel only toasts it.
 */
sealed interface UpdateDisplayNameResult {
    data object Success : UpdateDisplayNameResult
    data class Failed(val message: String) : UpdateDisplayNameResult
}

class AuthManager(
    private val context: Context,
    // S1 (security fix): the @Singleton GroupRepository (injected by
    // Hilt — same instance GroupsViewModel observes, so stopping its
    // listeners here really stops them). Nullable with a null default so
    // unit tests can still construct AuthManager(context) directly; in
    // production Hilt always provides it, and sign-out without it logs
    // a warning instead of clearing group data.
    private val groupRepository: GroupRepository? = null,
    // S3 PR-1 test seam: the Firestore operations account deletion
    // needs ([AccountDeleteRemote]). Nullable with a null default so
    // unit tests can inject a fake and drive deleteAccount end to
    // end; in production Hilt always uses the real Firestore
    // implementation. Same nullable-param pattern as groupRepository.
    private val accountDeleteRemote: AccountDeleteRemote? = null,
    // S3 PR-1 test seam: the signed-in FirebaseAuth. Null in
    // production — Firebase.auth is used. Unit tests pass a Mockito
    // mock so deleteAccount can run its signed-in path (Robolectric
    // runs no FirebaseApp, so the real auth is always null there).
    authOverride: FirebaseAuth? = null,
    // S3 PR-1 test seam: clearing credential state suspends on the
    // CredentialManager binder, which has no implementation under
    // Robolectric — deleteAccount's success path hung forever in CI
    // (runs 1278-1282: the abort path completes, the success path
    // never reaches onComplete) at clearCredentialState. Nullable
    // lambda, null in production (the real clear runs); tests pass a
    // no-op. Same nullable-param pattern as accountDeleteRemote and
    // authOverride. Both call sites (sign-out and delete-account) go
    // through [clearCredentialState] so they can never drift apart.
    private val clearCredentialStateOverride: (suspend () -> Unit)? = null,
    // Group poll wiring test seam: scheduling the periodic poll on
    // sign-in (see the auth-state listener in init). Nullable lambda,
    // null in production (the real GroupPollWorker.schedule runs);
    // tests pass a counter so the sign-in -> schedule wiring is
    // provable without a WorkManager instance under Robolectric.
    // Same nullable-param pattern as clearCredentialStateOverride.
    private val groupPollSchedulerOverride: ((Context) -> Unit)? = null
) {
    // Nullable: Firebase is unavailable when google-services.json is absent (e.g. CI builds).
    private val auth: FirebaseAuth? = authOverride ?: try {
        Firebase.auth
    } catch (e: Exception) {
        Log.w(TAG, "FirebaseAuth unavailable: ${e.message}")
        null
    }
    // S3 PR-1: resolved lazily — the Firestore implementation reads
    // the database id from resources, which must never be touched on
    // the guest path or in tests that inject a fake.
    private val deleteRemote: AccountDeleteRemote by lazy {
        accountDeleteRemote
            ?: FirestoreAccountDeleteRemote(context.getString(R.string.firestore_database_id))
    }
    private val credentialManager: CredentialManager = CredentialManager.create(context)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _userState = MutableStateFlow<NudgyUser?>(extractUser())
    val userState: StateFlow<NudgyUser?> = _userState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    // Delete-account runs in this scope, NOT in a composable's scope.
    // NudgyAppScaffold's rememberCoroutineScope dies the moment the
    // deletion succeeds (sign-out removes the scaffold from the
    // composition), which used to cancel the completion path and surface
    // "The coroutine scope left the composition" as a user error, and
    // left isLoading stuck on "Deleting…". This scope lives as long as
    // the AuthManager, so sign-out cannot cancel the deletion.
    private val deleteScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Clears the saved credential state (sign-out and account
     * deletion). The override (S3 PR-1 test seam) runs instead of the
     * real binder call when one is injected; production always runs
     * the real clear.
     */
    private suspend fun clearCredentialState() {
        clearCredentialStateOverride?.invoke()
            ?: credentialManager.clearCredentialState(ClearCredentialStateRequest())
    }

    init {
        val isGuest = prefs.getBoolean(KEY_IS_GUEST, false)
        val explicitlySignedOut = prefs.getBoolean(KEY_EXPLICITLY_SIGNED_OUT, false)
        if (isGuest && !explicitlySignedOut && auth?.currentUser == null) {
            _userState.value = NudgyUser(
                uid = GUEST_USER_ID,
                displayName = "Guest User",
                email = "guest@nudgy.local",
                isGuest = true
            )
        }

        auth?.addAuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            // Session identity for the group outbox, noted
            // synchronously under its lock: a poll worker that
            // read the previous account's uid must refuse adoption
            // over this session instead of purging its pending
            // writes (CodeRabbit Major, PR #295 full review).
            GroupPendingWriteStore.noteSessionTransition(user?.uid)
            if (user != null) {
                prefs.edit()
                    .putString(KEY_ACTIVE_USER_ID, user.uid)
                    .putBoolean(KEY_IS_GUEST, false)
                    .putBoolean(KEY_EXPLICITLY_SIGNED_OUT, false)
                    .apply()
                _userState.value = NudgyUser(
                    uid = user.uid,
                    displayName = resolveDisplayName(user.displayName, user.email),
                    email = resolveEmail(user.email),
                    photoUrl = user.photoUrl?.toString(),
                    isGuest = false
                )
                // Group poll wiring: a signed-in user gets the hourly
                // background poll (shared lists/items/comments +
                // notice summary). This listener is the one place
                // every sign-in path flows through — interactive,
                // silent, and a returning session (the listener fires
                // once on registration with the current user) — so
                // scheduling here covers fresh install and app start
                // without depending on the Groups screen ever being
                // opened. Guests never reach this branch, and
                // sign-out cancels the work in
                // GroupRepository.clearAllLocalGroupsForSignOut.
                // schedule() enqueues UNIQUE work with KEEP, so a
                // repeat event (re-registration, account switch)
                // never duplicates the poll.
                scheduleGroupPoll()
            } else if (!prefs.getBoolean(KEY_IS_GUEST, false)) {
                _userState.value = null
            }
        }
    }

    /**
     * Enqueues the group background poll, best effort: WorkManager
     * may be uninitialized in unit tests, and a scheduling failure
     * must never break sign-in itself. The failure is logged, not
     * swallowed silently — if this ever fires in production, the
     * poll is not running and the log says why. The next sign-in
     * event (or app start with a live session) retries it.
     */
    private fun scheduleGroupPoll() {
        try {
            (groupPollSchedulerOverride ?: GroupPollWorker::schedule)(context)
        } catch (e: Exception) {
            Log.w(TAG, "Group poll schedule failed: ${e.message}")
        }
    }

    fun continueAsGuest() {
        GroupPendingWriteStore.noteSessionTransition(null)
        val guest = NudgyUser(
            uid = GUEST_USER_ID,
            displayName = "Guest User",
            email = "guest@nudgy.local",
            isGuest = true
        )
        prefs.edit()
            .putString(KEY_ACTIVE_USER_ID, GUEST_USER_ID)
            .putBoolean(KEY_IS_GUEST, true)
            .putBoolean(KEY_EXPLICITLY_SIGNED_OUT, false)
            .apply()
        _userState.value = guest
    }

    private fun extractUser(): NudgyUser? {
        val user = auth?.currentUser
        if (user != null) {
            prefs.edit()
                .putString(KEY_ACTIVE_USER_ID, user.uid)
                .apply()
            return NudgyUser(
                uid = user.uid,
                displayName = resolveDisplayName(user.displayName, user.email),
                email = resolveEmail(user.email),
                photoUrl = user.photoUrl?.toString()
            )
        }
        return null
    }

    private fun getWebClientId(): String {
        return try {
            val resId = context.resources.getIdentifier(
                "default_web_client_id", "string", context.packageName
            )
            if (resId != 0) {
                context.getString(resId)
            } else {
                // No direct R.string reference here on purpose: that resource is
                // generated by the google-services plugin, so referencing it
                // breaks builds where google-services.json is absent (CI).
                ""
            }
        } catch (e: Exception) {
            Log.e(TAG, "Missing default_web_client_id string resource", e)
            ""
        }
    }

    /**
     * Silent Auto-Sign-In on App Startup
     */
    fun attemptSilentSignIn(scope: CoroutineScope) {
        if (auth?.currentUser != null) {
            _userState.value = extractUser()
            return
        }

        val explicitlySignedOut = prefs.getBoolean(KEY_EXPLICITLY_SIGNED_OUT, false)
        if (explicitlySignedOut) {
            Log.d(TAG, "Silent sign-in skipped: user explicitly signed out")
            return
        }

        if (prefs.getBoolean(KEY_IS_GUEST, false)) {
            _userState.value = NudgyUser(
                uid = GUEST_USER_ID,
                displayName = "Guest User",
                email = "guest@nudgy.local",
                isGuest = true
            )
            return
        }

        val clientId = getWebClientId()
        if (clientId.isEmpty()) return

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        val firebaseAuth = auth ?: return

        scope.launch {
            try {
                val result = credentialManager.getCredential(context, request)
                val credential = result.credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                    val authResult = firebaseAuth.signInWithCredential(authCredential).await()
                    val user = authResult.user
                    if (user != null) {
                        prefs.edit()
                            .putBoolean(KEY_EXPLICITLY_SIGNED_OUT, false)
                            .putBoolean(KEY_IS_GUEST, false)
                            .putString(KEY_ACTIVE_USER_ID, user.uid)
                            .apply()
                        migrateGuestDataToUser(user.uid)
                        syncUserToFirestore(user.uid, user.displayName, user.email, user.photoUrl?.toString())
                    }
                }
            } catch (e: Exception) {
                // Expected when no prior authorized account is stored on device
                Log.d(TAG, "Silent sign-in not available: ${e.message}")
            }
        }
    }

    /**
     * Interactive Google Sign-In with Credential Manager
     */
    fun signInWithGoogle(
        activity: Activity,
        scope: CoroutineScope,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val clientId = getWebClientId()
        if (clientId.isEmpty()) {
            val error = "Google Sign-In configuration missing: client ID not found"
            _errorMessage.value = error
            onError(error)
            return
        }

        val firebaseAuth = auth ?: run {
            val error = "Google Sign-In unavailable: Firebase is not configured in this build (missing google-services.json). Use Guest Mode, or a build with Firebase set up."
            _errorMessage.value = error
            onError(error)
            return
        }

        _isLoading.value = true
        _errorMessage.value = null

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val result = credentialManager.getCredential(activity, request)
                val credential = result.credential
                val isGoogleToken = credential is CustomCredential && (
                    credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL ||
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL ||
                    credential.type.contains("google", ignoreCase = true)
                )

                if (isGoogleToken && credential is CustomCredential) {
                    val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                    val authResult = firebaseAuth.signInWithCredential(authCredential).await()
                    val user = authResult.user

                    if (user != null) {
                        prefs.edit()
                            .putBoolean(KEY_EXPLICITLY_SIGNED_OUT, false)
                            .putBoolean(KEY_IS_GUEST, false)
                            .putString(KEY_ACTIVE_USER_ID, user.uid)
                            .apply()
                        migrateGuestDataToUser(user.uid)
                        syncUserToFirestore(user.uid, user.displayName, user.email, user.photoUrl?.toString())
                        _userState.value = NudgyUser(
                            uid = user.uid,
                            displayName = resolveDisplayName(user.displayName, user.email),
                            email = resolveEmail(user.email),
                            photoUrl = user.photoUrl?.toString(),
                            isGuest = false
                        )
                        withContext(Dispatchers.Main) {
                            onSuccess()
                        }
                    } else {
                        failSignIn("Sign-in failed: no user was returned. Please try again.", onError)
                    }
                } else {
                    failSignIn("Sign-in failed: unexpected credential type (${credential.type}). Please try again.", onError)
                }
            } catch (e: GetCredentialCancellationException) {
                // On emulators this also fires when no Google account / Play Services
                // is available, so never fail silently here.
                Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}")
                failSignIn("Sign-in didn't complete. If you're testing on an emulator, add a Google account first (Settings \u2192 Accounts), or continue as Guest.", onError)
            } catch (e: NoCredentialException) {
                Log.w(TAG, "No credential available: ${e.message}")
                failSignIn("No Google account found on this device. Add a Google account in Settings \u2192 Accounts, or continue as Guest.", onError)
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                val isCancelled = e.message?.contains("cancel", ignoreCase = true) == true
                if (isCancelled) {
                    failSignIn("Sign-in didn't complete. If you're testing on an emulator, add a Google account first (Settings \u2192 Accounts), or continue as Guest.", onError)
                } else {
                    failSignIn("Sign-in failed: ${e.localizedMessage ?: "unknown error"}. On an emulator, add a Google account or continue as Guest.", onError)
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun failSignIn(message: String, onError: (String) -> Unit) {
        _errorMessage.value = message
        onError(message)
    }

    /**
     * Migrate local guest-created tasks, memories, calendar events, and chat messages
     * to the authenticated user account so nothing is lost.
     */
    suspend fun migrateGuestDataToUser(newUserId: String) = withContext(Dispatchers.IO) {
        if (newUserId.isBlank() || newUserId == GUEST_USER_ID) return@withContext
        try {
            val db = NudgyDatabase.getInstance(context)
            // ONE transaction (CodeRabbit PR #276): chat rows now
            // carry stored task snapshots (turnItemsRaw), so the
            // transfer must never split linked rows from their
            // tasks. Interrupted mid-transfer, everything stays
            // under the guest id together and the next sign-in
            // adopts the whole set — never tasks under account A
            // with their chat snapshots left for account B.
            db.withTransaction {
                db.taskDao().reassignUser(GUEST_USER_ID, newUserId)
                db.memoryDao().reassignUser(GUEST_USER_ID, newUserId)
                db.chatDao().reassignUser(GUEST_USER_ID, newUserId)
                db.calendarDao().reassignUser(GUEST_USER_ID, newUserId)
                db.dailyBriefDao().reassignUser(GUEST_USER_ID, newUserId)
            }
            Log.d(TAG, "Migrated all local guest data to user $newUserId")
        } catch (e: Exception) {
            Log.e(TAG, "Error migrating guest data", e)
        }
    }

    /**
     * Store or update user metadata in Firestore
     */
    private suspend fun syncUserToFirestore(
        uid: String,
        displayName: String?,
        email: String?,
        photoUrl: String?
    ) = withContext(Dispatchers.IO) {
        if (uid == GUEST_USER_ID) return@withContext
        try {
            val dbId = context.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            val userDoc = db.collection("users").document(uid)

            val resolvedName = resolveDisplayName(displayName, email)
            val resolvedEmail = resolveEmail(email)

            val payload = hashMapOf<String, Any>(
                "userId" to uid,
                "displayName" to resolvedName,
                "email" to resolvedEmail,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (photoUrl != null) {
                payload["photoUrl"] = photoUrl
            }
            payload["preferredLanguage"] = "en"
            payload["workingHoursStart"] = "09:00"
            payload["workingHoursEnd"] = "18:00"
            payload["streakCount"] = 1

            userDoc.set(payload, SetOptions.merge()).await()
        } catch (e: Exception) {
            Log.w(TAG, "Firestore user profile sync warning: ${e.message}")
        }
    }

    /**
     * Step 2-2 — renames the signed-in user (name only, no photo).
     *
     * Persistence is the Firebase Auth profile itself
     * ([FirebaseUser.updateProfile]): the top-level displayName is
     * populated from the Google account only on account creation,
     * so an edit made here survives later Google sign-ins (the
     * provider's name lives separately in providerData). No
     * Firestore-override source of truth is needed.
     *
     * The write is three steps, in order: updateProfile, then the
     * `users/{uid}` merge-write (so the Firestore doc is current
     * without waiting for the next sign-in's syncUserToFirestore —
     * which would write the same edited name anyway), then
     * [FirebaseUser.reload] + an explicit [_userState] update — the
     * AuthStateListener is NOT relied on to fire after updateProfile.
     * A failure at any step returns [UpdateDisplayNameResult.Failed]
     * and the name is unchanged everywhere. Robolectric cannot drive
     * this (real Firebase) — the live path is a device-test item.
     */
    suspend fun updateDisplayName(displayName: String): UpdateDisplayNameResult =
        withContext(Dispatchers.IO) {
            val trimmed = displayName.trim()
            val user = auth?.currentUser
            if (trimmed.isBlank() || user == null) {
                return@withContext UpdateDisplayNameResult.Failed(
                    context.getString(R.string.settings_profile_edit_failed)
                )
            }
            try {
                user.updateProfile(
                    UserProfileChangeRequest.Builder().setDisplayName(trimmed).build()
                ).await()
                val db = FirebaseFirestore.getInstance(
                    context.getString(R.string.firestore_database_id)
                )
                db.collection("users").document(user.uid).set(
                    mapOf<String, Any>(
                        "displayName" to trimmed,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
                user.reload().await()
                _userState.value = NudgyUser(
                    uid = user.uid,
                    displayName = resolveDisplayName(user.displayName, user.email),
                    email = resolveEmail(user.email),
                    photoUrl = user.photoUrl?.toString()
                )
                UpdateDisplayNameResult.Success
            } catch (e: FirebaseAuthRecentLoginRequiredException) {
                Log.w(TAG, "updateDisplayName needs a recent sign-in")
                UpdateDisplayNameResult.Failed(
                    context.getString(R.string.settings_profile_edit_needs_sign_in)
                )
            } catch (e: Exception) {
                Log.w(TAG, "updateDisplayName failed: ${e.message}")
                UpdateDisplayNameResult.Failed(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.settings_profile_edit_failed)
                )
            }
        }

    /**
     * Sign Out
     */
    fun signOut(scope: CoroutineScope, onComplete: () -> Unit = {}) {
        // Note the transition NOW, not when the async group clear
        // below lands: a stale poll worker must refuse adoption
        // from this moment, and the outgoing account's pending
        // writes isolate immediately.
        GroupPendingWriteStore.noteSessionTransition(null)
        auth?.signOut()
        prefs.edit()
            .clear()
            .putBoolean(KEY_EXPLICITLY_SIGNED_OUT, true)
            .apply()
        // C5: the BYOK key lives in "nudgy_settings", not in the auth
        // prefs cleared above — remove it here so the next account on
        // a shared device cannot silently spend this user's key.
        clearByokKey()
        _userState.value = null
        scope.launch {
            // S1: drop ALL local group data BEFORE the guest session
            // starts — the groups tables have no userId column and every
            // read is unfiltered, so without this the next account (or
            // guest) sees the previous user's groups, join codes and
            // cached member names. Runs first so onComplete never lands
            // on a Groups tab that still shows stale rows. Both sign-out
            // entry points (Settings, YourNudgySheet) flow through here.
            try {
                groupRepository?.clearAllLocalGroupsForSignOut()
                    ?: Log.w(TAG, "signOut without a GroupRepository — local group data NOT cleared")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to clear local group data on sign-out", e)
            }
            try {
                clearCredentialState()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to clear credential state", e)
            } finally {
                withContext(Dispatchers.Main) {
                    onComplete()
                }
            }
        }
    }

    /**
     * Delete Account (Google Play Policy Compliant)
     * Performs a full coordinated purge across Firestore subcollections, local Room database,
     * and voice/audio file caches.
     */
    // NOTE: no scope parameter on purpose — the deletion runs in
    // deleteScope (see above), never in a composable's scope.
    fun deleteAccount(onComplete: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val user = auth?.currentUser
        if (user == null) {
            val uid = getActiveUserId(context)
            deleteScope.launch(Dispatchers.IO) {
                purgeLocalData(uid)
                withContext(Dispatchers.Main) {
                    prefs.edit().clear().putBoolean(KEY_EXPLICITLY_SIGNED_OUT, true).apply()
                    // C5: also drop the BYOK key (lives in
                    // "nudgy_settings", not the auth prefs cleared above).
                    clearByokKey()
                    _userState.value = null
                    onComplete()
                }
            }
            return
        }

        _isLoading.value = true
        deleteScope.launch {
            try {
                val uid = user.uid

                withContext(Dispatchers.IO) {
                    // S3 PR-1 — own groups FIRST (D3 cascade via
                    // GroupRepository), before the membership purge
                    // below: the cascade reads and the trace cleanup
                    // both need the user to still be a member —
                    // purging membership first would DENY the
                    // cascade's subcollection reads (all require
                    // isGroupMember). B1: any failure aborts the
                    // deletion here, the account stays intact, retry
                    // is possible. Without a GroupRepository (direct
                    // construction in unit tests only — Hilt always
                    // injects it) the group cleanup is skipped and
                    // the rest of the purge runs as before.
                    if (groupRepository != null) {
                        when (val result = groupRepository.deleteOwnedGroupsAndClearTraces(uid)) {
                            is GroupResult.Ok -> Unit
                            is GroupResult.Err -> throw IllegalStateException(
                                "Account deletion aborted: group cleanup failed (${result.error})"
                            )
                        }
                    }
                    deleteRemote.purgeUserSubcollection(uid, "tasks")
                    deleteRemote.purgeUserSubcollection(uid, "memories")
                    deleteRemote.purgeUserSubcollection(uid, "events")
                    // Also remove the user's membership entries from every
                    // group (via the groupMemberships mirror) and the mirror
                    // itself. No "chats" purge: nothing in the app uses
                    // users/{uid}/chats and the rules have no match for it,
                    // so listing it denied the whole deletion
                    // (PERMISSION_DENIED on the delete-account test).
                    // llmUsage is deliberately NOT purged: the rules forbid
                    // deleting it (allow delete: if false) so the daily cap
                    // cannot be reset by deleting the counter; the docs
                    // become unreachable once the account is gone.
                    purgeGroupMemberships(uid)
                    // B1: the user-doc delete must fail loudly too. If it
                    // throws, deleteAccount aborts before user.delete()
                    // (and before the local purge below), leaving the
                    // account intact so the user can retry when back online.
                    deleteRemote.deleteUserDoc(uid)
                    purgeLocalData(uid)
                }

                // The auth user is deleted LAST because the Firestore purge
                // above needs the live session (per-user rules). But delete()
                // refuses on stale sessions — previously that stranded the
                // user: data already gone, account alive, no way forward.
                // Now: re-authenticate with Google and retry once. If the
                // user cancels, fail honestly — the account still exists
                // (its data already removed) and deletion can be retried
                // after a fresh sign-in.
                try {
                    user.delete().await()
                } catch (e: FirebaseAuthRecentLoginRequiredException) {
                    if (!reauthenticateWithGoogle(user)) {
                        throw Exception("Google requires a fresh sign-in to delete your account. Your data has been removed; please sign in again and retry account deletion to finish.")
                    }
                    user.delete().await()
                }
                clearCredentialState()
                prefs.edit().clear().putBoolean(KEY_EXPLICITLY_SIGNED_OUT, true).apply()
                // C5: also drop the BYOK key (lives in "nudgy_settings",
                // not the auth prefs cleared above).
                clearByokKey()
                _userState.value = null
                withContext(Dispatchers.Main) {
                    onComplete()
                }
            } catch (e: CancellationException) {
                // Never surface a cancellation as a deletion failure, and
                // never swallow it: a cancelled delete must propagate so
                // structured concurrency stays sound. isLoading is reset
                // by the finally block below.
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Account deletion failed", e)
                val msg = e.localizedMessage ?: "Failed to delete account"
                _errorMessage.value = msg
                withContext(Dispatchers.Main) {
                    onError(msg)
                }
            } finally {
                // The sign-in flow already has this; the delete flow did
                // not, which left the button stuck on "Deleting…" after
                // the old UI scope died mid-delete. A finally runs on
                // every path, including cancellation.
                _isLoading.value = false
            }
        }
    }

    /**
     * Fresh Google re-authentication for sensitive operations. Returns true
     * when the user re-authenticated successfully.
     */
    private suspend fun reauthenticateWithGoogle(user: FirebaseUser): Boolean {
        val clientId = getWebClientId()
        if (clientId.isEmpty()) return false
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        return try {
            val result = credentialManager.getCredential(context, request)
            val credential = result.credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Re-authentication failed: ${e.message}")
            false
        }
    }

    /**
     * C5: remove the BYOK Gemini key from "nudgy_settings". Sign-out and
     * account deletion clear only "nudgy_auth_prefs", so without this
     * the key would survive and the next account on a shared device
     * would silently spend the previous user's key and quota.
     */
    private fun clearByokKey() {
        context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_CUSTOM_GEMINI_API_KEY)
            .apply()
    }

    /** Cancel every scheduled reminder alarm belonging to a user. */
    private suspend fun cancelAllRemindersForUser(userId: String) {
        try {
            val db = NudgyDatabase.getInstance(context)
            val reminderManager = com.nextgentool.nudgy.reminders.ReminderManager(context)
            db.taskDao().getAllTasksOnce(userId).forEach { task ->
                reminderManager.cancelReminder(task.id)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Reminder cancel error: ${e.message}")
        }
    }

    // Delete-account purge: remove the user's member doc from every group
    // they belong to, then the groupMemberships mirror docs themselves.
    // The mirror is read first (owner read is allowed); each member-doc
    // delete is a self-delete (allowed by the members rule). Deleting a
    // missing doc is a no-op success, so a stale mirror entry cannot fail
    // the purge. Any real failure rethrows (B1) and aborts the deletion.
    // S3 PR-1: runs AFTER the own-group cascade (deleteAccount) — the
    // cascade needs the user to still be a member.
    private suspend fun purgeGroupMemberships(uid: String) {
        for (gid in deleteRemote.listMembershipGroupIds(uid)) {
            deleteRemote.deleteMembership(uid, gid)
        }
    }

    private suspend fun purgeLocalData(userId: String) = withContext(Dispatchers.IO) {
        // Alarms first: once the task rows are gone their PendingIntents
        // can no longer be matched and cancelled.
        cancelAllRemindersForUser(userId)
        try {
            val db = NudgyDatabase.getInstance(context)
            db.taskDao().clearTasksForUser(userId)
            db.calendarDao().clearEventsForUser(userId)
            db.memoryDao().clearMemoriesForUser(userId)
            db.chatDao().clearMessages(userId)
            db.dailyBriefDao().clearBriefsForUser(userId)
            // C6: the groups tables have no userId column and every read
            // is unfiltered — without this, the next account on a shared
            // device would see the deleted user's groups (names, join
            // codes) and cached member names in the Groups tab. The
            // group clear lives in ONE place (GroupRepository) and is
            // reused here so sign-out and account deletion can never
            // drift apart; it also drops group task/event rows,
            // shared lists and poll state, which the old direct DAO
            // calls below never did.
            if (groupRepository != null) {
                groupRepository.clearAllLocalGroupsForSignOut()
            } else {
                // Direct-construction fallback (unit tests only — Hilt
                // always injects the repository in production).
                db.groupDao().clearAllGroups()
                db.groupMemberDao().clearAllMembers()
                db.sharedListDao().clearAllLists()
                db.sharedListItemDao().clearAllItems()
                db.sharedListCommentDao().clearAllComments()
                db.taskDao().deleteAllGroupTaskRows()
                db.calendarDao().deleteAllGroupEventRows()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Local DB purge error: ${e.message}")
        }
        try {
            context.cacheDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".pcm") || file.name.endsWith(".wav") || file.name.contains("audio") || file.name.contains("voice")) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio cache purge error: ${e.message}")
        }
        try {
            // Attachment files live in files/attachments/ and their
            // rows cascade away with the tasks above — without this
            // the files themselves would stay on the device forever,
            // unreachable by the app (privacy leak). Account deletion
            // is the destructive endpoint (sign-out retains tasks and
            // files by design), so the whole directory goes.
            java.io.File(context.filesDir, "attachments").deleteRecursively()
        } catch (e: Exception) {
            Log.w(TAG, "Attachment purge error: ${e.message}")
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    companion object {
        private const val TAG = "NudgyAuth"
        const val PREFS_NAME = "nudgy_auth_prefs"
        const val KEY_IS_GUEST = "is_guest"
        const val KEY_ACTIVE_USER_ID = "active_user_id"
        const val KEY_EXPLICITLY_SIGNED_OUT = "nudgy_explicitly_signed_out"
        const val GUEST_USER_ID = "guest_user_local"
        // C5: prefs file + key where the BYOK Gemini key lives
        // (written by YourNudgySheet, read by GeminiClient).
        private const val SETTINGS_PREFS_NAME = "nudgy_settings"
        private const val KEY_CUSTOM_GEMINI_API_KEY = "custom_gemini_api_key"

        fun resolveDisplayName(displayName: String?, email: String?): String {
            return displayName?.takeIf { it.isNotBlank() }
                ?: email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "User"
        }

        fun resolveEmail(email: String?): String {
            return email ?: ""
        }

        fun getActiveUserId(context: Context): String {
            val firebaseAuth = try { Firebase.auth } catch (e: Exception) { null }
            firebaseAuth?.currentUser?.uid?.let { return it }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getString(KEY_ACTIVE_USER_ID, "") ?: ""
        }
    }
}
