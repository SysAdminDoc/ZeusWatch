package com.sysadmindoc.nimbus.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sysadmindoc.nimbus.data.model.CurrentConditions
import com.sysadmindoc.nimbus.data.model.WeatherCode
import com.sysadmindoc.nimbus.data.repository.NimbusSettings
import com.sysadmindoc.nimbus.ui.theme.NimbusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Layout contract of the "Today's Details" card: two equal columns read in
 * pairs, even gaps, and paired cells that stay the same height when one of
 * them holds more text than its neighbour.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class WeatherDetailsGridRobolectricTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun cellsReadInPairsWithEvenGaps() {
        setGrid()
        val cells = cells()

        assertEquals(
            listOf(
                "Humidity", "Wind",
                "UV Index", "Pressure",
                "Visibility", "Dew Point",
                "Sunrise", "Sunset",
                "Cloud Cover", "Precipitation",
            ),
            cells.map { it.label },
        )
        val rows = cells.chunked(2)
        rows.forEach { (left, right) ->
            assertPx("${left.label} and ${right.label} start level", left.top, right.top)
            assertPx("${left.label} and ${right.label} are equally wide", left.width, right.width)
            assertPx("gap between ${left.label} and ${right.label}", px(12.dp), right.left - left.right)
        }
        rows.zipWithNext { above, below ->
            assertPx(
                "gap under ${above.first().label}",
                px(16.dp),
                below.first().top - above.maxOf { it.bottom },
            )
        }
        assertPx("every row starts at the same edge", rows.first().first().left, rows.last().first().left)
    }

    @Test
    fun pairedCellsStayTheSameHeightAtLargeFontSizes() {
        // At a 200% font size the gusts line and the wrapped wind reading make
        // the Wind cell taller than Humidity beside it.
        setGrid(fontScale = 2f)

        val rows = cells().chunked(2)
        assertEquals(5, rows.size)
        val uneven = rows.filter { (left, right) -> abs(left.height - right.height) > PIXEL }
            .map { (left, right) -> "${left.label} is ${left.height}px tall, ${right.label} ${right.height}px" }
        assertTrue("cells in a row differ in height: $uneven", uneven.isEmpty())
        assertTrue(
            "the test needs a row taller than the rest to mean anything",
            rows.maxOf { it.first().height } > rows.minOf { it.first().height },
        )
    }

    @Test
    fun snowAddsASixthRow() {
        setGrid(current = conditions(snowfall = 1.2, snowDepth = 0.3))

        val cells = cells()
        assertEquals(12, cells.size)
        assertEquals(listOf("Snowfall", "Snow Depth"), cells.takeLast(2).map { it.label })
        assertPx("the snow cells sit side by side", cells[10].top, cells[11].top)
    }

    @Test
    fun rightToLeftStartsEachRowOnTheRight() {
        setGrid(layoutDirection = LayoutDirection.Rtl)

        val byLabel = cells().associateBy { it.label }
        val humidity = byLabel.getValue("Humidity")
        val wind = byLabel.getValue("Wind")
        assertPx("Humidity and Wind share a row", humidity.top, wind.top)
        assertPx("gap between Wind and Humidity", px(12.dp), humidity.left - wind.right)
    }

    private fun setGrid(
        current: CurrentConditions = conditions(),
        fontScale: Float = 1f,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        composeTestRule.setContent {
            NimbusTheme {
                CompositionLocalProvider(
                    LocalUnitSettings provides NimbusSettings(),
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                    LocalLayoutDirection provides layoutDirection,
                ) {
                    // Scrolls like the main screen, so the card is never squeezed to the window height.
                    Box(Modifier.width(360.dp).verticalScroll(rememberScrollState())) {
                        WeatherDetailsGrid(current = current)
                    }
                }
            }
        }
    }

    /** The cells in reading order for a left-to-right layout: top to bottom, then left to right. */
    private fun cells(): List<Cell> = composeTestRule
        .onAllNodesWithTag(DETAILS_CELL_TEST_TAG, useUnmergedTree = true)
        .fetchSemanticsNodes()
        .map { node ->
            Cell(
                label = requireNotNull(node.firstText()) { "a details cell has no label" },
                left = node.positionInRoot.x,
                top = node.positionInRoot.y,
                width = node.size.width.toFloat(),
                height = node.size.height.toFloat(),
            )
        }
        .sortedWith(compareBy<Cell> { it.top }.thenBy { it.left })

    private fun SemanticsNode.firstText(): String? =
        config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: children.firstNotNullOfOrNull { it.firstText() }

    private fun px(dp: Dp): Float = with(composeTestRule.density) { dp.toPx() }

    private fun assertPx(message: String, expected: Float, actual: Float) =
        assertEquals(message, expected, actual, PIXEL)

    private fun conditions(snowfall: Double? = null, snowDepth: Double? = null) = CurrentConditions(
        temperature = 21.0,
        feelsLike = 20.0,
        humidity = 45,
        weatherCode = WeatherCode.CLEAR_SKY,
        isDay = true,
        windSpeed = 18.0,
        windDirection = 220,
        windGusts = 42.0,
        pressure = 1013.0,
        uvIndex = 6.0,
        visibility = 16000.0,
        dewPoint = 12.0,
        cloudCover = 30,
        precipitation = 0.0,
        snowfall = snowfall,
        snowDepth = snowDepth,
        dailyHigh = 24.0,
        dailyLow = 11.0,
        sunrise = "2026-06-01T05:32",
        sunset = "2026-06-01T20:21",
    )

    private data class Cell(
        val label: String,
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
    ) {
        val right: Float get() = left + width
        val bottom: Float get() = top + height
    }

    private companion object {
        const val PIXEL = 1f
    }
}
