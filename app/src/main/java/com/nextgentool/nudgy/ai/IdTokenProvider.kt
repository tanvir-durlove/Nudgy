package com.nextgentool.nudgy.ai

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Batch 3 PR-2 — the Firebase ID-token seam for the chat proxy
 * (spec chat-batch3-app-router-spec.md §3.2).
 *
 * The proxy verifies this token itself (RS256 + Google JWKS, Batch 2
 * PR-1); the app only attaches it as `Authorization: Bearer …`.
 * [forceRefresh] maps to `getIdToken(true)` and is used exactly once
 * after a 401 — the SDK caches the token otherwise and refreshes it
 * on its own before the 1-hour expiry.
 *
 * Returns null when there is no signed-in user (guest — the router
 * never calls the proxy then, D2) or Firebase is unavailable. The
 * token is never logged and never persisted by callers.
 *
 * Interface so unit tests substitute a fake; production gets
 * [FirebaseIdTokenProvider] via Hilt (AuthModule).
 */
interface IdTokenProvider {
    suspend fun idToken(forceRefresh: Boolean): String?
}

/** Production [IdTokenProvider]: the signed-in Firebase user's token. */
class FirebaseIdTokenProvider : IdTokenProvider {
    override suspend fun idToken(forceRefresh: Boolean): String? = try {
        // Firebase.auth throws when no FirebaseApp exists (CI builds
        // without google-services.json) — that is "no token", not a
        // crash, same as AuthManager's nullable-auth pattern.
        Firebase.auth.currentUser?.getIdToken(forceRefresh)?.await()?.token
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
