package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.push.FcmTokenProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirebaseConfigRobolectricTest {

    @Test
    fun `firebase options and app initialize from google-services resources`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val options = FirebaseOptions.fromResource(context)
        assertNotNull("FirebaseOptions.fromResource must not be null", options)
        assertEquals("instant-bonbon-432623-a7", options!!.projectId)
        assertEquals("559074711501", options.gcmSenderId)
        assertEquals("1:559074711501:android:ea166efe7b2ff4e9f99684", options.applicationId)
        assertTrue("FcmTokenProvider.isFirebaseConfigured must be true", FcmTokenProvider.isFirebaseConfigured(context))
        assertTrue("FirebaseApp.getApps must be non-empty", FirebaseApp.getApps(context).isNotEmpty())
    }
}
