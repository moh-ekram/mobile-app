package com.example.data.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException

enum class OperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE
}

data class FirestoreErrorInfo(
    val error: String,
    val operationType: OperationType,
    val path: String?,
    val userId: String? = null,
    val email: String? = null,
    val emailVerified: Boolean? = null
)

object FirestoreErrorHandler {
    private const val TAG = "FirestoreSync"

    fun handleFirestoreError(
        error: Throwable,
        operationType: OperationType,
        path: String?,
        auth: FirebaseAuth? = null
    ) {
        val currentUser = auth?.currentUser
        val code = (error as? FirebaseFirestoreException)?.code?.name ?: "UNKNOWN"
        val info = FirestoreErrorInfo(
            error = "[$code] ${error.message ?: error.javaClass.simpleName}",
            operationType = operationType,
            path = path,
            userId = currentUser?.uid,
            email = currentUser?.email,
            emailVerified = currentUser?.isEmailVerified
        )
        Log.e(
            TAG,
            "Firestore error op=${info.operationType} path=${info.path} uid=${info.userId} " +
                "verified=${info.emailVerified} err=${info.error}",
            error
        )
    }

    fun isPermissionDenied(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is FirebaseFirestoreException &&
                current.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    fun toUserFriendlyMessage(error: Throwable, fallback: String): String {
        val fsEx = error as? FirebaseFirestoreException
        return when (fsEx?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "Cloud permission denied. Ensure Firestore Rules are published and your account is verified."
            FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                "Session expired. Please sign in again."
            FirebaseFirestoreException.Code.UNAVAILABLE ->
                "Network unavailable. Changes are saved locally on this device."
            else -> error.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
        }
    }
}
