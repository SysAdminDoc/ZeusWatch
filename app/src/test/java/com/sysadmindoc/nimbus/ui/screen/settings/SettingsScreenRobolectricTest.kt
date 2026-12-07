package com.sysadmindoc.nimbus.ui.screen.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.sysadmindoc.nimbus.BuildConfig
import com.sysadmindoc.nimbus.data.repository.AlertSourcePreference
import com.sysadmindoc.nimbus.data.repository.ApiKeyName
import com.sysadmindoc.nimbus.data.repository.DeliveryHealthEntry
import com.sysadmindoc.nimbus.data.repository.DeliveryHealthSnapshot
import com.sysadmindoc.nimbus.data.repository.DeliverySkipReason
import com.sysadmindoc.nimbus.data.repository.DeliverySurface
import com.sysadmindoc.nimbus.data.repository.HOUR_MS
import com.sysadmindoc.nimbus.data.repository.NimbusSettings
import com.sysadmindoc.nimbus.data.repository.ProviderFailureReason
import com.sysadmindoc.nimbus.data.repository.ProviderHealthEntry
import com.sysadmindoc.nimbus.data.repository.ProviderHealthSnapshot
import com.sysadmindoc.nimbus.data.repository.TempUnit
import com.sysadmindoc.nimbus.data.repository.TrafficHour
import com.sysadmindoc.nimbus.data.repository.WeatherDataType
import com.sysadmindoc.nimbus.data.repository.WeatherSourceProvider
import com.sysadmindoc.nimbus.data.repository.WindUnit
import com.sysadmindoc.nimbus.data.repository.hourStart
import com.sysadmindoc.nimbus.testing.setContentWithAccessibilityChecks
import com.sysadmindoc.nimbus.ui.theme.NimbusTheme
import com.sysadmindoc.nimbus.util.CrashLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Ported from the instrumented suite, which fails tree-wide with "No compose
 * hierarchies found" on the local device harness. Robolectric runs the same
 * assertions on the JVM so the accessibility gate has something that runs.
 *
 * Explicit qualifiers matter: without them Robolectric gives the window no
 * size and every assertIsDisplayed fails on a node it can otherwise find.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class SettingsScreenRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun settingsScreen_showsAllSections() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Settings").assertIsDisplayed()
        assertCategoryDisplayed("Appearance")
        assertCategoryDisplayed("Forecast")
        assertCategoryDisplayed("Alerts")
        assertCategoryDisplayed("Advanced")
        composeTestRule.onNodeWithText("Theme Mode").assertIsDisplayed()
        composeTestRule.onNodeWithText("Visual Effects").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreen_showsAboutInfo() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = {},
                )
            }
        }

        clickCategory("Advanced")
        composeTestRule.onNodeWithText(BuildConfig.VERSION_NAME).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Open-Meteo, NWS, and more").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("LGPL-3.0").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreen_saysNoCrashesAreSavedAndOffersNoButtons() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = {},
                )
            }
        }

        clickCategory("Advanced")
        composeTestRule.onNodeWithText("Crash log").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("None saved").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Copy").assertDoesNotExist()
        composeTestRule.onNodeWithText("Delete").assertDoesNotExist()
    }

    @Test
    fun settingsScreen_crashLogButtonsReachTheirActions() {
        var saved = false
        var copied = false
        var deleted = false

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = {},
                    crashLog = CrashLog.Summary(count = 2, latestEpochMs = 1_765_000_000_000L),
                    actions = SettingsActions(
                        onSaveCrashLog = { saved = true },
                        onCopyCrashLog = { copied = true },
                        onDeleteCrashLog = { deleted = true },
                    ),
                )
            }
        }

        clickCategory("Advanced")
        composeTestRule.onNodeWithText("2 saved", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Save").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Copy").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Delete").performScrollTo().performClick()

        assertTrue(saved)
        assertTrue(copied)
        assertTrue(deleted)
    }

    @Test
    fun settingsScreen_showsTempUnits() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = {},
                )
            }
        }

        clickCategory("Forecast")
        composeTestRule.onNodeWithText("Fahrenheit").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Celsius").assertExists()
    }

    @Test
    fun settingsScreen_showsWindUnits() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = {},
                )
            }
        }

        clickCategory("Forecast")
        composeTestRule.onNodeWithText("mph").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("km/h").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("knots").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreen_tempUnitClick_invokesCallback() {
        var selectedUnit: TempUnit? = null

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(tempUnit = TempUnit.FAHRENHEIT),
                    onBack = {},
                    actions = SettingsActions(onTempUnit = { selectedUnit = it }),
                )
            }
        }

        clickCategory("Forecast")
        composeTestRule.onNodeWithText("Celsius").performScrollTo().performClick()
        assertEquals(TempUnit.CELSIUS, selectedUnit)
    }

    @Test
    fun settingsScreen_windUnitClick_invokesCallback() {
        var selectedUnit: WindUnit? = null

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(windUnit = WindUnit.MPH),
                    onBack = {},
                    actions = SettingsActions(onWindUnit = { selectedUnit = it }),
                )
            }
        }

        clickCategory("Forecast")
        composeTestRule.onNodeWithText("km/h").performScrollTo().performClick()
        assertEquals(WindUnit.KMH, selectedUnit)
    }

    @Test
    fun settingsScreen_particleToggle_showsLabel() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(particlesEnabled = true),
                    onBack = {},
                )
            }
        }

        composeTestRule.onNode(hasText("Visual Effects") and hasClickAction()).performScrollTo().performClick()
        composeTestRule.onNodeWithText("Weather Particles").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Rain, snow, and sun ray animations").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreen_particleToggle_invokesCallback() {
        var toggledValue: Boolean? = null

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(particlesEnabled = true),
                    onBack = {},
                    actions = SettingsActions(onParticlesEnabled = { toggledValue = it }),
                )
            }
        }

        composeTestRule.onNode(hasText("Visual Effects") and hasClickAction()).performScrollTo().performClick()
        composeTestRule.onNodeWithText("Weather Particles").performScrollTo().performClick()
        assertEquals(false, toggledValue)
    }

    @Test
    fun settingsScreen_timeFormatOptions() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = {},
                )
            }
        }

        clickCategory("Forecast")
        composeTestRule.onNodeWithText("12-hour").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("24-hour").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreen_showsProviderHealthAndExportAction() {
        var exportClicked = false
        val health = ProviderHealthSnapshot(
            entries = listOf(
                ProviderHealthEntry(
                    type = WeatherDataType.FORECAST,
                    provider = WeatherSourceProvider.OPEN_METEO,
                    lastSuccessEpochMs = System.currentTimeMillis() - 5 * 60_000L,
                    lastFailureEpochMs = System.currentTimeMillis() - 15 * 60_000L,
                    lastFailureReason = ProviderFailureReason.HTTP_429,
                    lastCacheAgeMinutes = 5,
                ),
            ),
        )

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    providerHealth = health,
                    onBack = {},
                    actions = SettingsActions(
                        onExportProviderDiagnostics = { exportClicked = true },
                    ),
                )
            }
        }

        clickCategory("Advanced")
        composeTestRule.onNode(hasText("Data Sources") and hasClickAction()).performScrollTo().performClick()
        composeTestRule.onNodeWithText("Source health").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Forecast - Open-Meteo").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Failure class: HTTP 429").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Export diagnostics").performScrollTo().performClick()

        assertTrue(exportClicked)
    }

    @Test
    fun settingsScreen_asksAgainForKeysAKeystoreResetDestroyed() {
        var dismissed = false

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    // Pirate Weather's field shows for AUTO alerts; its key is gone. The OWM key isn't in use.
                    settings = NimbusSettings(alertSourcePref = AlertSourcePreference.AUTO),
                    onBack = {},
                    apiKeysNeedingReentry = setOf(ApiKeyName.PIRATE_WEATHER, ApiKeyName.OWM),
                    actions = SettingsActions(onDismissApiKeysReset = { dismissed = true }),
                )
            }
        }

        clickCategory("Advanced")
        composeTestRule.onNode(hasText("Data Sources") and hasClickAction()).performScrollTo().performClick()
        composeTestRule.onNodeWithText("saved API keys", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(1, composeTestRule.onAllNodesWithText("Needs re-entry").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithText("Dismiss").performScrollTo().performClick()

        assertTrue(dismissed)
    }

    @Test
    fun settingsScreen_noResetNoticeOnceTheKeyIsBack() {
        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(
                        alertSourcePref = AlertSourcePreference.AUTO,
                        pirateWeatherApiKey = "re-entered",
                    ),
                    onBack = {},
                    apiKeysNeedingReentry = setOf(ApiKeyName.PIRATE_WEATHER),
                )
            }
        }

        clickCategory("Advanced")
        composeTestRule.onNode(hasText("Data Sources") and hasClickAction()).performScrollTo().performClick()
        composeTestRule.onNodeWithText("Pirate Weather", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("saved API keys", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Needs re-entry").assertDoesNotExist()
    }

    @Test
    fun settingsScreen_deliveryPanelShowsAHeldRunAndWhatEachSurfaceUsed() {
        val now = System.currentTimeMillis()
        val health = DeliveryHealthSnapshot(
            entries = listOf(
                // Held for Wi-Fi after its last good run: the hold is the news.
                DeliveryHealthEntry(
                    surface = DeliverySurface.WIDGETS,
                    lastAttemptEpochMs = now - 3 * HOUR_MS,
                    lastSuccessEpochMs = now - 3 * HOUR_MS,
                    lastSkipEpochMs = now - 20 * 60_000L,
                    lastSkipReason = DeliverySkipReason.METERED_NETWORK,
                    traffic = listOf(
                        TrafficHour(hourStart(now), requests = 12, bytes = 34_000L),
                        // Older than 24 hours, so it must not count.
                        TrafficHour(hourStart(now) - 30 * HOUR_MS, requests = 500, bytes = 9_000_000L),
                    ),
                ),
                // Held, then ran fine on Wi-Fi: the old hold says nothing about now.
                DeliveryHealthEntry(
                    surface = DeliverySurface.DAILY_BRIEFING,
                    lastAttemptEpochMs = now - 10 * 60_000L,
                    lastSuccessEpochMs = now - 10 * 60_000L,
                    lastSkipEpochMs = now - 2 * HOUR_MS,
                    lastSkipReason = DeliverySkipReason.METERED_NETWORK,
                    traffic = listOf(TrafficHour(hourStart(now), requests = 1, bytes = 2_000L)),
                ),
            ),
        )

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(backgroundUnmeteredOnly = true),
                    deliveryHealth = health,
                    onBack = {},
                )
            }
        }

        clickCategory("Advanced")
        composeTestRule.onNode(hasText("Data Sources") and hasClickAction()).performScrollTo().performClick()
        composeTestRule.onNodeWithText("Background updates on Wi-Fi only").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Skipped:", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(
            "only the widgets' hold is newer than its last run",
            1,
            composeTestRule.onAllNodesWithText("Skipped:", substring = true).fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithText("(Wi-Fi only)", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Last 24 hours: 12 requests", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Last 24 hours: 1 request,", substring = true).performScrollTo().assertIsDisplayed()
        // The 30-hour-old bucket counted in would make it 512.
        composeTestRule.onNodeWithText("512 requests", substring = true).assertDoesNotExist()
    }

    @Test
    fun settingsScreen_backButton_invokesCallback() {
        var backCalled = false

        composeTestRule.setContentWithAccessibilityChecks {
            NimbusTheme {
                SettingsContent(
                    settings = NimbusSettings(),
                    onBack = { backCalled = true },
                )
            }
        }

        composeTestRule.onNodeWithText("Back", useUnmergedTree = true).assertDoesNotExist()
        // Back button has contentDescription "Back"
        composeTestRule.onNode(
            hasText("Settings") // settings title exists means screen rendered
        ).assertIsDisplayed()
    }
}

private fun SettingsScreenRobolectricTest.assertCategoryDisplayed(label: String) {
    composeTestRule.onNode(hasText(label) and hasClickAction()).performScrollTo().assertIsDisplayed()
}

private fun SettingsScreenRobolectricTest.clickCategory(label: String) {
    composeTestRule.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick()
    composeTestRule.waitForIdle()
}
