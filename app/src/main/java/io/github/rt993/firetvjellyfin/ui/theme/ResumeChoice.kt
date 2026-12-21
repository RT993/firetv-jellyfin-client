package io.github.rt993.firetvjellyfin.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.rt993.firetvjellyfin.R
import org.jellyfin.sdk.model.api.BaseItemDto

/*
 * "Resume or Start over" for part-watched films and episodes: Details shows both as buttons, and
 * everywhere that starts playback straight away asks with [ResumeChoiceDialog].
 */

/** Where [this] was left off, in Jellyfin ticks - 0 if it's unwatched or finished. */
fun BaseItemDto.resumeTicks(): Long {
    val data = userData ?: return 0L
    if (data.played) return 0L
    return data.playbackPositionTicks.coerceAtLeast(0L)
}

/** A resume point as "41:19" or "1:02:13". */
fun formatResumeTime(ticks: Long): String {
    val totalSeconds = ticks / 10_000_000L
    val hours = totalSeconds / 3600
    val minutes = totalSeconds / 60 % 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

/** Asks whether to carry on from [item]'s resume point or start it again. Focus starts on Resume. */
@Composable
fun ResumeChoiceDialog(item: BaseItemDto, onResume: () -> Unit, onStartOver: () -> Unit, onDismiss: () -> Unit) {
    val resumeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { resumeFocus.requestFocus() } }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .background(TreeHouseSurface, RoundedCornerShape(20.dp))
                .border(1.dp, TreeHouseAccent.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                .padding(28.dp),
        ) {
            Text(
                item.name.orEmpty(),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = MetadataFont,
                fontWeight = FontWeight.Bold,
                color = TreeHouseTextPrimary,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onResume, modifier = Modifier.focusRequester(resumeFocus)) {
                    Text(stringResource(R.string.resume_from_format, formatResumeTime(item.resumeTicks())))
                }
                Button(onClick = onStartOver) {
                    Text(stringResource(R.string.start_over))
                }
            }
        }
    }
}
