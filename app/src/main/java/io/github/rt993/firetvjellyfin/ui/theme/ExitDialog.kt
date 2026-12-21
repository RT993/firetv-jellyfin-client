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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.rt993.firetvjellyfin.R

/** "Exit TreeHouse?" when Back is pressed on Home. Focus starts on Stay; Back closes it too. */
@Composable
fun ExitConfirmDialog(onExit: () -> Unit, onStay: () -> Unit) {
    val stayFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { stayFocus.requestFocus() } }
    Dialog(onDismissRequest = onStay) {
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .background(TreeHouseSurface, RoundedCornerShape(20.dp))
                .border(1.dp, TreeHouseAccent.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                .padding(28.dp),
        ) {
            Text(stringResource(R.string.exit_title), style = MaterialTheme.typography.headlineSmall, color = TreeHouseTextPrimary)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onStay, modifier = Modifier.focusRequester(stayFocus)) { Text(stringResource(R.string.exit_stay)) }
                Button(onClick = onExit) { Text(stringResource(R.string.exit_confirm)) }
            }
        }
    }
}
