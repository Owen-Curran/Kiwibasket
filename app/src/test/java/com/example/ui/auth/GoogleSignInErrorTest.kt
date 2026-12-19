package com.example.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class GoogleSignInErrorTest {
    @Test
    fun `developer console error explains signing certificate configuration`() {
        val message = googleSignInFailureMessage(
            Exception("10: [28444] Developer console is not set up correctly")
        )

        assertEquals(
            "Google Sign-In is not configured for this app build. Install the latest signed " +
                "release APK; if this is a development build, register its signing certificate " +
                "SHA-1 in Firebase and download the updated google-services.json.",
            message
        )
    }

    @Test
    fun `unregistered OAuth error explains signing certificate configuration`() {
        val message = googleSignInFailureMessage(
            Exception("This android application is not registered to use OAuth2.0")
        )

        assertEquals(
            "Google Sign-In is not configured for this app build. Install the latest signed " +
                "release APK; if this is a development build, register its signing certificate " +
                "SHA-1 in Firebase and download the updated google-services.json.",
            message
        )
    }

    @Test
    fun `unrelated error keeps its original detail`() {
        val error = Exception("Network unavailable")

        assertEquals("Network unavailable", googleSignInFailureMessage(error))
    }

    @Test
    fun `blank error still produces a readable message`() {
        assertEquals("Sign in failed", googleSignInFailureMessage(Exception()))
    }
}
