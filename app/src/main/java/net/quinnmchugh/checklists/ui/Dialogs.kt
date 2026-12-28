package net.quinnmchugh.checklists.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.DocumentSection
import net.quinnmchugh.checklists.core.ListName
import net.quinnmchugh.checklists.core.NameProblem
import net.quinnmchugh.checklists.core.WatchContent
import net.quinnmchugh.checklists.core.WatchText

/** The texts of a dialog that asks for the name of a list. */
data class NameDialogTexts(val title: String, val confirm: String, val note: String? = null)

/**
 * Asks for the name of a list. It tells what is wrong with a name while the person types.
 *
 * Args:
 *   texts: The texts of the dialog.
 *   initial: The name at the start.
 *   taken: The names that other files have.
 *   onCancel: Closes the dialog.
 *   onConfirm: Uses the name and closes the dialog. Returns false if that failed, so the dialog stays open.
 */
@Composable
fun NameDialog(
    texts: NameDialogTexts,
    initial: String,
    taken: Collection<String>,
    onCancel: () -> Unit,
    onConfirm: suspend (String) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }
    var hasFailed by rememberSaveable { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    val name = ListName.clean(field.text)
    val problem = ListName.problem(name, taken)
    val canConfirm = problem == null && !isBusy

    fun confirm() {
        if (!canConfirm) return
        isBusy = true
        scope.launch {
            hasFailed = !onConfirm(name)
            isBusy = false
        }
    }

    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(texts.title) },
        text = {
            NameField(
                field = field,
                problem = problem,
                hasFailed = hasFailed,
                note = texts.note,
                onChange = {
                    field = it
                    hasFailed = false
                },
                onDone = ::confirm,
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = ::confirm, enabled = canConfirm) { Text(texts.confirm) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * A text field for the name of a list. Below it is what is wrong with the name, or a note.
 *
 * It is separate from the dialog, because tests cannot run a dialog with the cursor in a text field.
 *
 * Args:
 *   field: The typed text and the cursor.
 *   problem: What is wrong with the name, or null.
 *   hasFailed: Whether the name could not be used for another reason.
 *   note: What to show if nothing is wrong, or null.
 *   onChange: Takes the changed text.
 *   onDone: Reacts to the Done key of the keyboard.
 *   modifier: Changes how the text field looks or behaves.
 */
@Composable
fun NameField(
    field: TextFieldValue,
    problem: NameProblem?,
    hasFailed: Boolean,
    note: String?,
    onChange: (TextFieldValue) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = field,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(stringResource(R.string.name)) },
        supportingText = { Text(nameHint(ListName.clean(field.text), problem, hasFailed) ?: note.orEmpty()) },
        isError = hasFailed || (problem != null && problem != NameProblem.EMPTY),
        singleLine = true,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

/** Tells what is wrong with a name, or what the watch shows of it. Returns null if there is nothing to say. */
@Composable
private fun nameHint(name: String, problem: NameProblem?, hasFailed: Boolean): String? = when (problem) {
    NameProblem.CHARACTERS -> stringResource(R.string.name_characters, ListName.FORBIDDEN)
    NameProblem.DOT -> stringResource(R.string.name_dot)
    NameProblem.LENGTH -> stringResource(R.string.name_length)
    NameProblem.TAKEN -> stringResource(R.string.name_taken)
    NameProblem.EMPTY, null -> {
        val limit = WatchContent.MAX_NAME_LENGTH
        val isCut = WatchText.convert(name, Int.MAX_VALUE).length > limit
        when {
            hasFailed -> stringResource(R.string.not_saved)
            isCut -> stringResource(R.string.name_cut, WatchText.convert(name, limit))
            else -> null
        }
    }
}

/** Asks for the section that an item should move to. */
@Composable
fun SectionDialog(
    name: String,
    sections: List<DocumentSection>,
    onCancel: () -> Unit,
    onChoose: (DocumentSection) -> Unit,
) {
    val resources = LocalResources.current
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.move_to_section_title, name), maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                sections.forEach { section ->
                    Text(
                        sectionName(resources, section.heading),
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onChoose(section) }
                            .heightIn(min = 48.dp)
                            .wrapContentHeight()
                            .padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Asks before something is deleted. */
@Composable
fun DeleteDialog(title: String, text: String, onCancel: () -> Unit, onDelete: () -> Unit) =
    ConfirmDialog(title, text, stringResource(R.string.delete), onCancel, onDelete)

/** Asks before something that cannot be undone. The label [confirm] says what happens. */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Asks which version to keep after another app changed a file that is being edited. */
@Composable
fun ConflictDialog(list: String, onKeepMine: () -> Unit, onKeepOther: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.conflict_title, list)) },
        text = { Text(stringResource(R.string.conflict_text)) },
        confirmButton = { TextButton(onClick = onKeepMine) { Text(stringResource(R.string.keep_mine)) } },
        dismissButton = { TextButton(onClick = onKeepOther) { Text(stringResource(R.string.keep_other)) } },
    )
}
