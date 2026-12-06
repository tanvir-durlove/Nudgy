package com.nextgentool.nudgy.auth

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * S3 PR-1 — the Firestore operations account deletion needs, behind a
 * seam so unit tests can drive [AuthManager.deleteAccount] against a
 * fake (Robolectric runs no FirebaseApp, and the Firestore emulator is
 * broken on this VM — D3's proof: it starts but every rules-evaluated
 * request 503s, even with allow-all rules).
 *
 * The production implementation is the exact call sequence
 * [AuthManager.deleteAccount] made before the seam existed — same
 * collections, same ordering. No behaviour changed here, only the
 * location of the calls. Same nullable-param pattern as
 * AuthManager's groupRepository: production (Hilt) always uses the
 * real implementation, tests inject a fake.
 */
interface AccountDeleteRemote {

    /** Deletes every doc in users/{uid}/{subcollection}. */
    suspend fun purgeUserSubcollection(uid: String, subcollection: String)

    /** Every group id in users/{uid}/groupMemberships. */
    suspend fun listMembershipGroupIds(uid: String): List<String>

    /** Deletes groups/{groupId}/members/{uid} and the mirror doc. */
    suspend fun deleteMembership(uid: String, groupId: String)

    /** Deletes users/{uid}. Its subcollections survive (Firestore does not cascade) — callers purge those first. */
    suspend fun deleteUserDoc(uid: String)
}

/** The production [AccountDeleteRemote]: thin Firestore forwarding. */
class FirestoreAccountDeleteRemote(
    private val databaseId: String
) : AccountDeleteRemote {

    private fun firestore(): FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)

    override suspend fun purgeUserSubcollection(uid: String, subcollection: String) {
        // B1: failures must NOT be swallowed. A failed purge aborts the
        // whole deletion (see AuthManager.deleteAccount) so the account
        // stays intact and the user can retry. Swallowing here used to
        // orphan the user's Firestore data forever once user.delete()
        // ran, because a re-signed-in user gets a new uid and can never
        // satisfy isOwner(oldUid) again.
        val collection = firestore().collection("users").document(uid)
            .collection(subcollection)
        try {
            val snapshot = collection.get().await()
            for (doc in snapshot.documents) {
                doc.reference.delete().await()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Subcollection purge error (users/$uid/$subcollection): ${e.message}")
            throw e
        }
    }

    override suspend fun listMembershipGroupIds(uid: String): List<String> =
        firestore().collection("users").document(uid)
            .collection("groupMemberships")
            .get().await().documents.map { it.id }

    override suspend fun deleteMembership(uid: String, groupId: String) {
        firestore().collection("groups").document(groupId)
            .collection("members").document(uid).delete().await()
        firestore().collection("users").document(uid)
            .collection("groupMemberships").document(groupId).delete().await()
    }

    override suspend fun deleteUserDoc(uid: String) {
        firestore().collection("users").document(uid).delete().await()
    }

    private companion object {
        private const val TAG = "NudgyAuth"
    }
}
