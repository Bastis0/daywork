package de.daywork.app.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.Res
import de.daywork.app.generated.resources.already_running
import de.daywork.app.generated.resources.already_running_hint
import de.daywork.app.generated.resources.ok
import org.jetbrains.compose.resources.stringResource

/** Content of the small window a second start shows before it exits. */
@Composable
fun AlreadyRunning(onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.Start) {
            Text(stringResource(Res.string.already_running), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.already_running_hint), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onClose, modifier = Modifier.focusRequester(focus)) { Text(stringResource(Res.string.ok)) }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
