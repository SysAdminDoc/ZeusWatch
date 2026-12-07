package com.sysadmindoc.nimbus.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * NX-119: a fresh install finishes onboarding and then lands on the main
 * screen, which shows What's New while `lastSeenVersionCode` is below the
 * installed version. Onboarding has to mark that version as seen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class UserPreferencesOnboardingTest {

    @Test
    fun `finishing onboarding marks the installed version's What's New as seen`() = runBlocking {
        val prefs = UserPreferences(ApplicationProvider.getApplicationContext<Context>())
        assertEquals(0, prefs.lastSeenVersionCode.first())

        prefs.completeOnboarding(TempUnit.CELSIUS, StarterCardSet.STANDARD, installedVersionCode = 116)

        assertEquals(116, prefs.lastSeenVersionCode.first())
        assertEquals(true, prefs.settings.first().onboardingComplete)
    }
}
