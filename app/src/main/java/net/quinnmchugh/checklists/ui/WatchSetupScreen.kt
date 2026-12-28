package net.quinnmchugh.checklists.ui

import android.content.ClipData
import android.content.Intent
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.sync.Gadgetbridge

/** Explains how to connect the watch through Gadgetbridge. */
@Composable
fun WatchSetupScreen(watch: WatchUi, gadgetbridge: Intent?, onUseOtherWatch: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    Scaffold(topBar = { BackTopBar(stringResource(R.string.watch), onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).readableWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(watchStatus(watch), style = MaterialTheme.typography.titleMedium)
            if (watch.isOtherWaiting) {
                WarningText(stringResource(R.string.other_watch_explanation))
                Button(onClick = onUseOtherWatch) { Text(stringResource(R.string.use_other_watch)) }
            }
            // Someone whose watch works rarely needs the steps again
            var isOpen by rememberSaveable { mutableStateOf(!watch.hasCurrentLists) }
            SetupHeading(isOpen, onOpenChange = { isOpen = it })
            if (isOpen) SetupSteps()
            Text(
                stringResource(R.string.not_synced_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(if (watch.lastContact == null) R.string.no_message_yet else R.string.had_message))
            Step(1, R.string.repair_disconnect)
            Step(2, R.string.repair_forget)
            Step(3, R.string.repair_bluetooth)
            Step(4, R.string.repair_connect)
            if (gadgetbridge != null) {
                Button(onClick = { context.startActivity(gadgetbridge) }) {
                    Text(stringResource(R.string.open_gadgetbridge))
                }
            } else {
                WarningText(stringResource(R.string.gadgetbridge_missing))
            }
        }
    }
}

/** The title of the steps. A tap opens or closes them. */
@Composable
private fun SetupHeading(isOpen: Boolean, onOpenChange: (Boolean) -> Unit) {
    fun toggle(): Boolean {
        onOpenChange(!isOpen)
        return true
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onOpenChange(!isOpen) }.semantics {
            heading()
            if (isOpen) collapse(action = ::toggle) else expand(action = ::toggle)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.setup_steps), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(painterResource(R.drawable.ic_expand), contentDescription = null, Modifier.rotate(if (isOpen) 180f else 0f))
    }
}

@Composable
private fun SetupSteps() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.setup_intro))
        Step(1, R.string.setup_step_firmware)
        Step(2, R.string.setup_step_settings)
        Step(3, R.string.setup_step_write)
        Step(4, R.string.setup_step_notify)
        Step(5, R.string.setup_step_filter)
        CopyableValue(Gadgetbridge.CHARACTERISTIC, R.string.copy_filter)
        Step(6, R.string.setup_step_package)
        CopyableValue(Gadgetbridge.APP_PACKAGE, R.string.copy_package)
        Step(7, R.string.setup_step_reconnect)
    }
}

@Composable
private fun Step(number: Int, @StringRes text: Int) {
    val formatted = boldText(LocalResources.current.getText(text))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$number.")
        Text(formatted)
    }
}

/** Keeps the bold parts of a text from the app's resources. */
private fun boldText(text: CharSequence): AnnotatedString = buildAnnotatedString {
    append(text.toString())
    if (text is Spanned) {
        text.getSpans(0, text.length, StyleSpan::class.java).forEach {
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), text.getSpanStart(it), text.getSpanEnd(it))
        }
    }
}

/** A value to paste into Gadgetbridge. */
@Composable
private fun CopyableValue(value: String, @StringRes copyLabel: Int) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = stringResource(copyLabel)
    Row(Modifier.fillMaxWidth().padding(start = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) {
            Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClick = { scope.launch { clipboard.setClipEntry(ClipData.newPlainText(label, value).toClipEntry()) } }) {
            Icon(painterResource(R.drawable.ic_copy), contentDescription = label)
        }
    }
}
