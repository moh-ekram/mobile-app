package com.example.data.firebase

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

sealed class GoogleSignInResult {
    data class Success(val user: FirebaseUser) : GoogleSignInResult()
    data object Cancelled : GoogleSignInResult()
    data class Error(val message: String) : GoogleSignInResult()
}

sealed class PhoneVerificationEvent {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken
    ) : PhoneVerificationEvent()

    data class AutoVerified(val user: FirebaseUser) : PhoneVerificationEvent()
    data class Failed(val message: String) : PhoneVerificationEvent()
}

class FirebaseAuthManager(
    private val context: Context,
    val auth: FirebaseAuth = Firebase.auth
) {
    private val credentialManager: CredentialManager by lazy {
        CredentialManager.create(context)
    }

    val currentUser: FirebaseUser?
        get() = auth.currentUser

    val authStateFlow: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser)
        }
        auth.addAuthStateListener(listener)
        trySend(auth.currentUser)
        awaitClose {
            auth.removeAuthStateListener(listener)
        }
    }

    suspend fun signInWithGoogle(activity: Activity): GoogleSignInResult {
        val webClientId = context.getString(R.string.default_web_client_id).trim()
        if (webClientId.isBlank()) {
            return GoogleSignInResult.Error("Google Sign-In is not configured in google-services.json.")
        }

        return try {
            val googleOption = GetSignInWithGoogleOption.Builder(serverClientId = webClientId)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()

            val response = credentialManager.getCredential(
                request = request,
                context = activity
            )
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCredential = GoogleAuthProvider.getCredential(
                    googleIdTokenCredential.idToken,
                    null
                )
                val authResult = auth.signInWithCredential(firebaseCredential).await()
                val user = authResult.user
                    ?: return GoogleSignInResult.Error("Google sign-in returned no user.")
                GoogleSignInResult.Success(user)
            } else {
                GoogleSignInResult.Error("Unexpected credential type received.")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.Error(
                "No Google account found on this device. Add a Google account in device settings or use Email / Phone."
            )
        } catch (e: GetCredentialException) {
            Log.e(TAG, "CredentialManager failure: ${e.message}", e)
            GoogleSignInResult.Error(
                e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: "Google Sign-In failed. Check SHA-1 fingerprint & Play Services on this device."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Google sign-in error: ${e.message}", e)
            GoogleSignInResult.Error(e.localizedMessage ?: "Google Sign-In failed.")
        }
    }

    suspend fun signInWithEmail(email: String, password: String): Result<FirebaseUser> {
        return try {
            val res = auth.signInWithEmailAndPassword(email.trim(), password).await()
            val user = res.user ?: return Result.failure(Exception("Authentication returned no user."))
            Result.success(user)
        } catch (e: FirebaseAuthInvalidUserException) {
            Result.failure(Exception("No account found for this email. Switch to Create Account to sign up."))
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            Result.failure(Exception("Incorrect email or password."))
        } catch (e: Exception) {
            Result.failure(Exception(mapAuthException(e)))
        }
    }

    suspend fun signUpWithEmail(email: String, password: String): Result<FirebaseUser> {
        return try {
            val res = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val user = res.user ?: return Result.failure(Exception("Registration returned no user."))
            try {
                if (!user.isEmailVerified) {
                    user.sendEmailVerification().await()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Verification email dispatch skipped/failed: ${e.message}")
            }
            Result.success(user)
        } catch (e: FirebaseAuthUserCollisionException) {
            Result.failure(Exception("An account already exists with this email. Switch to Sign In."))
        } catch (e: Exception) {
            Result.failure(Exception(mapAuthException(e)))
        }
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> {
        val clean = email.trim()
        if (clean.isBlank() || !clean.contains("@")) {
            return Result.failure(Exception("Enter your email address first."))
        }
        return try {
            auth.sendPasswordResetEmail(clean).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(mapAuthException(e)))
        }
    }

    suspend fun sendEmailVerification(): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(Exception("Not signed in."))
        return try {
            user.sendEmailVerification().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(mapAuthException(e)))
        }
    }

    suspend fun reloadUser(): Result<FirebaseUser?> {
        val user = auth.currentUser ?: return Result.success(null)
        return try {
            user.reload().await()
            Result.success(auth.currentUser)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun startPhoneVerification(
        activity: Activity,
        rawPhoneNumber: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        onEvent: (PhoneVerificationEvent) -> Unit
    ) {
        val normalized = normalizePhoneNumber(rawPhoneNumber)
        if (!normalized.startsWith("+") || normalized.count { it.isDigit() } < 8) {
            onEvent(
                PhoneVerificationEvent.Failed(
                    "Enter a valid phone number with country code (e.g. +8801XXXXXXXXX)."
                )
            )
            return
        }

        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                auth.signInWithCredential(credential)
                    .addOnSuccessListener { result ->
                        val user = result.user
                        if (user != null) {
                            onEvent(PhoneVerificationEvent.AutoVerified(user))
                        } else {
                            onEvent(PhoneVerificationEvent.Failed("Phone verification succeeded but no user returned."))
                        }
                    }
                    .addOnFailureListener { err ->
                        onEvent(PhoneVerificationEvent.Failed(mapAuthException(err)))
                    }
            }

            override fun onVerificationFailed(e: FirebaseException) {
                Log.e(TAG, "Phone verification failed: ${e.message}", e)
                onEvent(PhoneVerificationEvent.Failed(mapAuthException(e)))
            }

            override fun onCodeSent(
                verificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                onEvent(PhoneVerificationEvent.CodeSent(verificationId, token))
            }
        }

        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(normalized)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
        if (resendToken != null) {
            builder.setForceResendingToken(resendToken)
        }
        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    }

    suspend fun verifyPhoneOtp(verificationId: String, smsCode: String): Result<FirebaseUser> {
        val cleanCode = smsCode.trim()
        if (cleanCode.length < 4) {
            return Result.failure(Exception("Enter the 6-digit verification code."))
        }
        return try {
            val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
            val result = auth.signInWithCredential(credential).await()
            val user = result.user ?: return Result.failure(Exception("Verification failed."))
            Result.success(user)
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            Result.failure(Exception("Invalid verification code. Please check the SMS and try again."))
        } catch (e: Exception) {
            Result.failure(Exception(mapAuthException(e)))
        }
    }

    suspend fun signOut() {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.d(TAG, "clearCredentialState skipped: ${e.message}")
            }
            try {
                auth.signOut()
            } catch (e: Exception) {
                Log.w(TAG, "auth.signOut error: ${e.message}")
            }
        }
    }

    fun normalizePhoneNumber(input: String): String {
        val trimmed = input.trim().replace(" ", "").replace("-", "")
        if (trimmed.startsWith("+")) return trimmed
        // Convenience for Bangladesh 11-digit mobile numbers like 017xxxxxxxx
        if (trimmed.startsWith("01") && trimmed.length == 11 && trimmed.all { it.isDigit() }) {
            return "+88$trimmed"
        }
        if (trimmed.startsWith("880") && trimmed.all { it.isDigit() }) {
            return "+$trimmed"
        }
        return trimmed
    }

    private fun mapAuthException(e: Exception): String {
        val msg = e.localizedMessage ?: e.message ?: "Authentication error"
        return when {
            msg.contains("PASSWORD_LOGIN_DISABLED", ignoreCase = true) ->
                "Email/Password sign-in is disabled in Firebase Console."
            msg.contains("TOO_MANY_REQUESTS", ignoreCase = true) ||
                msg.contains("blocked all requests", ignoreCase = true) ->
                "Too many attempts. Please wait a moment and try again."
            msg.contains("BILLING_NOT_ENABLED", ignoreCase = true) ->
                "Phone SMS requires Firebase Blaze plan or a test phone number in Firebase Console."
            msg.contains("INVALID_PHONE_NUMBER", ignoreCase = true) ->
                "Invalid phone number format. Include country code (e.g. +8801XXXXXXXXX)."
            msg.contains("weak-password", ignoreCase = true) ||
                msg.contains("at least 6 characters", ignoreCase = true) ->
                "Password must be at least 6 characters."
            msg.contains("network error", ignoreCase = true) ->
                "Network error. Check your internet connection and try again."
            else -> msg
        }
    }

    companion object {
        private const val TAG = "FirebaseAuthManager"
    }
}
