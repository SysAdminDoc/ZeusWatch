package com.sysadmindoc.nimbus.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Grid
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sysadmindoc.nimbus.R
import com.sysadmindoc.nimbus.data.model.CurrentConditions
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import com.sysadmindoc.nimbus.ui.theme.NimbusOverlayInk
import com.sysadmindoc.nimbus.ui.theme.NimbusTextSecondary
import com.sysadmindoc.nimbus.ui.theme.NimbusTextTertiary
import com.sysadmindoc.nimbus.ui.theme.ScaleColors
import com.sysadmindoc.nimbus.ui.theme.textTint
import com.sysadmindoc.nimbus.util.WeatherFormatter

@Composable
fun WeatherDetailsGrid(
    current: CurrentConditions,
    modifier: Modifier = Modifier,
    hourly: List<com.sysadmindoc.nimbus.data.model.HourlyConditions> = emptyList(),
) {
    val s = LocalUnitSettings.current

    WeatherCard(
        titleRes = R.string.card_type_details_grid,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.details_intro),
            style = MaterialTheme.typography.bodySmall,
            color = NimbusTextSecondary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        // Cells fill the grid in pairs, left to right. Each row is as tall as
        // its taller cell, so a cell with a second label line or a wrapped
        // reading no longer stands taller than its neighbour.
        Grid(
            config = {
                // minmax(0, 1fr) rather than a bare 1fr: two equal halves
                // whatever the cells hold, as the weighted Row gave before.
                repeat(DETAIL_COLUMNS) { column(minmax(0.dp, 1.fr)) }
                columnGap(12.dp)
                rowGap(16.dp)
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            DetailCell(DetailItem(Icons.Filled.WaterDrop, stringResource(R.string.humidity), WeatherFormatter.formatHumidity(current.humidity)))
            DetailCell(
                DetailItem(
                    Icons.Outlined.Air, stringResource(R.string.wind),
                    WeatherFormatter.formatWindSpeed(current.windSpeed, current.windDirection, s),
                    subtitle = current.windGusts?.let {
                        stringResource(R.string.forecast_gusts_value, WeatherFormatter.formatWindSpeed(it, s))
                    },
                ),
            )
            DetailCell(
                DetailItem(
                    Icons.Outlined.WbSunny,
                    stringResource(R.string.card_type_uv_index),
                    WeatherFormatter.formatUvIndex(current.uvIndex),
                    stringResource(WeatherFormatter.uvDescriptionRes(current.uvIndex)),
                ),
            )
            DetailCell(
                DetailItem(
                    Icons.Filled.Compress, stringResource(R.string.pressure),
                    WeatherFormatter.formatPressure(current.pressure, s),
                    subtitle = WeatherFormatter.pressureTrendRes(hourly)?.let { stringResource(it) },
                ),
            )
            DetailCell(DetailItem(Icons.Filled.Visibility, stringResource(R.string.visibility), WeatherFormatter.formatVisibility(current.visibility, s)))
            DetailCell(
                DetailItem(
                    Icons.Outlined.Thermostat, stringResource(R.string.dew_point),
                    if (current.dewPoint != null) WeatherFormatter.formatDewPoint(current.dewPoint, s) else "--",
                    subtitle = current.dewPoint?.let { stringResource(WeatherFormatter.dewPointComfortRes(it)) },
                    subtitleColor = current.dewPoint?.let { dewPointComfortColor(it) },
                ),
            )
            DetailCell(DetailItem(Icons.Outlined.WbSunny, stringResource(R.string.sunrise), WeatherFormatter.formatTime(current.sunrise, s)))
            DetailCell(DetailItem(Icons.Outlined.WbTwilight, stringResource(R.string.sunset), WeatherFormatter.formatTime(current.sunset, s)))
            DetailCell(DetailItem(Icons.Outlined.Cloud, stringResource(R.string.card_type_cloud_cover), WeatherFormatter.formatCloudCover(current.cloudCover)))
            DetailCell(DetailItem(Icons.Filled.WaterDrop, stringResource(R.string.precipitation), WeatherFormatter.formatPrecipitation(current.precipitation, s)))
            // Snowfall row (shown when snow is present)
            if ((current.snowfall ?: 0.0) > 0 || (current.snowDepth ?: 0.0) > 0) {
                DetailCell(DetailItem(Icons.Outlined.AcUnit, stringResource(R.string.snowfall), current.snowfall?.let { WeatherFormatter.formatSnowfall(it, s) } ?: "--"))
                DetailCell(DetailItem(Icons.Outlined.AcUnit, stringResource(R.string.details_snow_depth), current.snowDepth?.let { WeatherFormatter.formatSnowDepth(it, s) } ?: "--"))
            }
        }
    }
}

private const val DETAIL_COLUMNS = 2

/** Marks each cell of the details card so layout tests can measure it. */
internal const val DETAILS_CELL_TEST_TAG = "details_cell"

private data class DetailItem(
    val icon: ImageVector,
    val label: String,
    val value: String,
    val subtitle: String? = null,
    val subtitleColor: androidx.compose.ui.graphics.Color? = null,
)

@Composable
private fun DetailCell(item: DetailItem) {
    Column(
        modifier = Modifier
            // Stretch to the grid track so both cells of a row share its height.
            .fillMaxSize()
            .testTag(DETAILS_CELL_TEST_TAG)
            .clip(RoundedCornerShape(10.dp))
            .background(NimbusOverlayInk.copy(alpha = 0.04f))
            .border(1.dp, NimbusOverlayInk.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NimbusOverlayInk.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    item.icon,
                    contentDescription = item.label,
                    modifier = Modifier.size(18.dp),
                    tint = NimbusTextTertiary,
                )
            }
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(text = item.label, style = MaterialTheme.typography.labelMedium, color = NimbusTextSecondary)
                if (item.subtitle != null) {
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = item.subtitleColor?.let { textTint(it) } ?: NimbusTextTertiary,
                    )
                }
            }
        }
        Text(text = item.value, style = MaterialTheme.typography.titleMedium)
    }
}

private fun dewPointComfortColor(dewPointCelsius: Double): Color = when {
    dewPointCelsius < 10 -> ScaleColors.Blue300      // Dry — cool blue
    dewPointCelsius < 16 -> ScaleColors.Green300     // Comfortable — green
    dewPointCelsius < 21 -> ScaleColors.Orange300    // Slightly humid — amber
    dewPointCelsius < 24 -> ScaleColors.Orange500    // Muggy — orange
    else -> ScaleColors.Red400                       // Oppressive — red
}
