package io.github.rt993.firetvjellyfin.ui.theme

import android.content.Context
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.rt993.firetvjellyfin.R
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/*
 * "Delete from server" for films, shows and episodes: the remote's Menu (≡) button on an item
 * opens [DeleteItemDialog], which deletes it - files included - through
 * JellyfinRepository.deleteItem.
 */

/** What a card should do when Menu is pressed on [BaseItemDto]; null where deleting isn't offered. */
val LocalItemMenu = staticCompositionLocalOf<((BaseItemDto) -> Unit)?> { null }

/** Runs [action] when the remote's Menu button is pressed while this (or something inside it) has focus. */
fun Modifier.onMenuKey(action: () -> Unit): Modifier = onKeyEvent { event ->
    if (event.key != Key.Menu) return@onKeyEvent false
    if (event.type == KeyEventType.KeyUp) action()
    true
}

/** Menu on this card offers to delete [item], where the screen provides [LocalItemMenu]. */
@Composable
fun Modifier.itemMenu(item: BaseItemDto): Modifier {
    val onMenu = LocalItemMenu.current ?: return this
    return onMenuKey { onMenu(item) }
}

private val DeleteRed = Color(0xFFD64545)

/**
 * Confirms deleting [item]. Focus starts on Cancel, so a stray press of the centre button never
 * deletes anything. While [deleting] the buttons are disabled.
 */
@Composable
fun DeleteItemDialog(item: BaseItemDto, deleting: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    Dialog(onDismissRequest = { if (!deleting) onDismiss() }) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .background(TreeHouseSurface, RoundedCornerShape(20.dp))
                .border(1.dp, DeleteRed.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                .padding(28.dp),
        ) {
            Text(stringResource(R.string.delete_title), style = MaterialTheme.typography.headlineSmall, color = TreeHouseTextPrimary)
            Spacer(Modifier.height(10.dp))
            Text(
                item.name.orEmpty(),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = MetadataFont,
                fontWeight = FontWeight.Bold,
                color = TreeHouseTextPrimary,
            )
            Spacer(Modifier.height(12.dp))
            Text(stringResource(deleteMessage(item)), style = MaterialTheme.typography.bodyMedium, color = TreeHouseTextSecondary)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onDismiss, enabled = !deleting, modifier = Modifier.focusRequester(cancelFocus)) {
                    Text(stringResource(R.string.delete_cancel))
                }
                Button(
                    onClick = onConfirm,
                    enabled = !deleting,
                    colors = ButtonDefaults.colors(
                        containerColor = DeleteRed.copy(alpha = 0.25f),
                        contentColor = Color.White,
                        focusedContainerColor = DeleteRed,
                        focusedContentColor = Color.White,
                    ),
                ) {
                    Text(stringResource(if (deleting) R.string.delete_deleting else R.string.delete_confirm))
                }
            }
        }
    }
}

private fun deleteMessage(item: BaseItemDto): Int = when (item.type) {
    BaseItemKind.SERIES -> R.string.delete_message_series
    BaseItemKind.SEASON -> R.string.delete_message_season
    BaseItemKind.EPISODE -> R.string.delete_message_episode
    BaseItemKind.MOVIE -> R.string.delete_message_movie
    else -> R.string.delete_message_other
}

/** A short reason for a failed delete, for a toast. */
fun deleteFailureMessage(context: Context, error: Throwable): String {
    val status = (error as? InvalidStatusException)?.status
    return when (status) {
        401, 403 -> context.getString(R.string.delete_not_allowed)
        else -> context.getString(R.string.delete_failed, error.message ?: error.javaClass.simpleName)
    }
}
