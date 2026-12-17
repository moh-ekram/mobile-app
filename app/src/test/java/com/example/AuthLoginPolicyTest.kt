package com.example

import com.example.data.model.AuthLoginPolicy
import com.example.data.model.UserSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthLoginPolicyTest {

    private fun guestSession() = UserSession(
        userId = "guest_local",
        displayName = "Guest",
        isGuest = true,
        authMethod = "guest"
    )

    private fun signedInSession() = UserSession(
        userId = "uid_123",
        email = "learner@example.com",
        displayName = "Learner",
        isGuest = false,
        isGoogleUser = true,
        authMethod = "google"
    )

    @Test
    fun freshLaunchWithoutFirebaseUserOrEnteredFlagShowsLoginScreen() {
        assertFalse(
            AuthLoginPolicy.shouldRestoreGuestOnBoot(
                hasFirebaseUser = false,
                hasEnteredBefore = false
            )
        )
        assertTrue(AuthLoginPolicy.shouldShowLoginScreen(currentUser = null, showLoginOverlay = false))
        assertFalse(AuthLoginPolicy.canDismissLoginScreen(currentUser = null))
    }

    @Test
    fun guestSessionOpensLoginScreenOnlyWhenOverlayRequestedAndCanDismiss() {
        val guest = guestSession()
        assertTrue(
            AuthLoginPolicy.shouldRestoreGuestOnBoot(
                hasFirebaseUser = false,
                hasEnteredBefore = true
            )
        )
        assertFalse(AuthLoginPolicy.shouldShowLoginScreen(currentUser = guest, showLoginOverlay = false))
        assertTrue(AuthLoginPolicy.shouldShowLoginScreen(currentUser = guest, showLoginOverlay = true))
        assertTrue(AuthLoginPolicy.canDismissLoginScreen(currentUser = guest))
    }

    @Test
    fun guestIsNotTreatedAsSignedInAccount() {
        val guest = guestSession()
        assertFalse(AuthLoginPolicy.isSignedInAccount(currentUser = guest, hasFirebaseUser = false))
        assertFalse(AuthLoginPolicy.isSignedInAccount(currentUser = guest, hasFirebaseUser = true))
        assertFalse(AuthLoginPolicy.isSignedInAccount(currentUser = null, hasFirebaseUser = false))
    }

    @Test
    fun firebaseSignedInUserIsRecognizedAndSwitchAccountCanOpenLoginOverlay() {
        val user = signedInSession()
        assertTrue(AuthLoginPolicy.isSignedInAccount(currentUser = user, hasFirebaseUser = true))
        assertFalse(AuthLoginPolicy.shouldShowLoginScreen(currentUser = user, showLoginOverlay = false))
        assertTrue(AuthLoginPolicy.shouldShowLoginScreen(currentUser = user, showLoginOverlay = true))
        assertTrue(AuthLoginPolicy.canDismissLoginScreen(currentUser = user))
    }
}
