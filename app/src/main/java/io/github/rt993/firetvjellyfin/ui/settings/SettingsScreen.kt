package io.github.rt993.firetvjellyfin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.rt993.firetvjellyfin.R
import io.github.rt993.firetvjellyfin.data.AppSettings
import io.github.rt993.firetvjellyfin.data.AppSettings.SeasonalMode
import io.github.rt993.firetvjellyfin.data.AppSettings.SkipMode
import io.github.rt993.firetvjellyfin.data.AppSettings.SubtitleMode
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseBackground
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseTextPrimary
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseTextSecondary
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseTheme
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke

private val PillNavy = Color(0xFF0A3A6E)
private val PillBlue = Color(0xFF2A86D6)
private val PillLight = Color(0xFF4DA6F0)
private val PillRim = Color(0xFF8CC8F7)
private val PillGlass = Color(0x1AFFFFFF)

/**
 * The Settings page: subtitles and audio, what happens at the intro and the end of an episode,
 * delete-after-watching, seasonal themes, and the version with an update check. Each row is a
 * set of pills; picking one saves it straight away (AppSettings).
 */
@Composable
fun SettingsScreen(installedVersion: String) {
    // Re-read after each change so the pills show what's saved.
    var revision by remember { mutableStateOf(0) }
    fun changed() { revision++ }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    TreeHouseTheme {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF16202B), TreeHouseBackground))),
        ) {
            @Suppress("UNUSED_EXPRESSION") revision
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 56.dp, vertical = 40.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item {
                    Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium, color = TreeHouseTextPrimary)
                }

                item { Section(stringResource(R.string.settings_section_audio_subtitles)) }
                item {
                    val none = stringResource(R.string.settings_audio_file_default)
                    SettingRow(
                        label = stringResource(R.string.settings_audio_language),
                        options = listOf<Pair<String?, String>>(null to none) + AppSettings.languages,
                        selected = AppSettings.audioLanguage,
                        onSelect = { AppSettings.audioLanguage = it; changed() },
                        firstFocus = firstFocus,
                    )
                }
                item {
                    SettingRow(
                        label = stringResource(R.string.settings_subtitles),
                        options = listOf(
                            SubtitleMode.SERVER_DEFAULT to stringResource(R.string.settings_subtitles_server_default),
                            SubtitleMode.OFF to stringResource(R.string.settings_off),
                            SubtitleMode.ALWAYS to stringResource(R.string.settings_subtitles_always),
                            SubtitleMode.FOREIGN_ONLY to stringResource(R.string.settings_subtitles_foreign),
                        ),
                        selected = AppSettings.subtitleMode,
                        onSelect = { AppSettings.subtitleMode = it; changed() },
                    )
                }
                if (AppSettings.subtitleMode == SubtitleMode.ALWAYS || AppSettings.subtitleMode == SubtitleMode.FOREIGN_ONLY) {
                    item {
                        SettingRow(
                            label = stringResource(R.string.settings_subtitle_language),
                            options = AppSettings.languages,
                            selected = AppSettings.subtitleLanguage,
                            onSelect = { AppSettings.subtitleLanguage = it; changed() },
                        )
                    }
                }

                item { Section(stringResource(R.string.settings_section_watching)) }
                item {
                    SettingRow(
                        label = stringResource(R.string.settings_skip_intro),
                        options = listOf(
                            SkipMode.BUTTON to stringResource(R.string.settings_skip_button),
                            SkipMode.AUTOMATIC to stringResource(R.string.settings_skip_automatic),
                            SkipMode.OFF to stringResource(R.string.settings_off),
                        ),
                        selected = AppSettings.skipIntro,
                        onSelect = { AppSettings.skipIntro = it; changed() },
                    )
                }
                item {
                    SettingRow(
                        label = stringResource(R.string.settings_next_episode),
                        options = listOf(
                            5 to stringResource(R.string.settings_seconds_format, 5),
                            10 to stringResource(R.string.settings_seconds_format, 10),
                            15 to stringResource(R.string.settings_seconds_format, 15),
                            0 to stringResource(R.string.settings_next_episode_manual),
                        ),
                        selected = AppSettings.nextEpisodeCountdownSeconds,
                        onSelect = { AppSettings.nextEpisodeCountdownSeconds = it; changed() },
                    )
                }

                item { Section(stringResource(R.string.settings_section_library)) }
                item {
                    SettingRow(
                        label = stringResource(R.string.settings_delete_after_watching),
                        options = listOf(true to stringResource(R.string.settings_on), false to stringResource(R.string.settings_off)),
                        selected = AppSettings.offerDeleteAfterWatching,
                        onSelect = { AppSettings.offerDeleteAfterWatching = it; changed() },
                    )
                }

                item { Section(stringResource(R.string.settings_section_look)) }
                item {
                    SettingRow(
                        label = stringResource(R.string.settings_seasonal),
                        options = listOf(
                            SeasonalMode.AUTOMATIC to stringResource(R.string.settings_seasonal_automatic),
                            SeasonalMode.OFF to stringResource(R.string.settings_seasonal_off),
                            SeasonalMode.ON to stringResource(R.string.settings_seasonal_on),
                        ),
                        selected = AppSettings.seasonalThemes,
                        onSelect = { AppSettings.seasonalThemes = it; changed() },
                    )
                }

                item { Section(stringResource(R.string.settings_section_about)) }
                item { AboutRow(installedVersion) }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Column {
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = PillLight, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun <T> SettingRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    firstFocus: FocusRequester? = null,
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = TreeHouseTextPrimary)
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)) {
            items(options.size) { i ->
                val (value, text) = options[i]
                SettingPill(
                    text = text,
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    modifier = if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

/** A choice: glass when not picked, the liquid blue when picked, a bright rim when focused. */
@Composable
private fun SettingPill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.Transparent else PillGlass,
            focusedContainerColor = if (selected) Color.Transparent else Color(0x33FFFFFF),
            contentColor = if (selected) Color.White else TreeHouseTextSecondary,
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (selected) PillRim.copy(alpha = 0.6f) else Color(0x2EFFFFFF)), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, PillRim), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Box(
            Modifier
                .then(if (selected) Modifier.background(Brush.horizontalGradient(listOf(PillNavy, PillBlue, PillLight)), shape) else Modifier)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun AboutRow(installedVersion: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val checkingText = stringResource(R.string.settings_update_checking)
    val upToDate = stringResource(R.string.settings_update_current)
    val privateRepo = stringResource(R.string.settings_update_private)
    val offline = stringResource(R.string.settings_update_failed)
    val availableFormat = stringResource(R.string.settings_update_available_format)
    Column {
        Text(stringResource(R.string.settings_version_format, installedVersion), style = MaterialTheme.typography.bodyLarge, color = TreeHouseTextPrimary)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = !checking,
                onClick = {
                    checking = true
                    status = checkingText
                    scope.launch {
                        status = when (val result = UpdateCheck.latest()) {
                            is UpdateCheck.Result.Latest ->
                                if (UpdateCheck.isNewer(result.version, installedVersion)) availableFormat.format(result.version) else upToDate
                            UpdateCheck.Result.Private -> privateRepo
                            UpdateCheck.Result.Failed -> offline
                        }
                        checking = false
                    }
                },
            ) { Text(stringResource(R.string.settings_update_check)) }
            Spacer(Modifier.width(20.dp))
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TreeHouseTextSecondary, modifier = Modifier.fillMaxWidth()) }
        }
    }
}
