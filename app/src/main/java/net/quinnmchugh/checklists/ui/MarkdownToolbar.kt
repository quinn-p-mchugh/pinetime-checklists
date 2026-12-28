package net.quinnmchugh.checklists.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.InlineMarkdown
import net.quinnmchugh.checklists.core.MarkdownSource

/**
 * A button that changes the text.
 *
 * @property isOn Whether the text at the cursor already has what the button adds. Null if the button never removes it.
 * @property use Changes the text, or returns null if it can do nothing at the cursor.
 */
private class MarkdownTool(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val isOn: ((MarkdownSource) -> Boolean)? = null,
    val use: (MarkdownSource) -> MarkdownSource?,
)

private val TOOLS = listOf(
    MarkdownTool(R.string.tool_checkbox, R.drawable.ic_checkbox, MarkdownSource::hasCheckbox, MarkdownSource::withCheckbox),
    MarkdownTool(R.string.tool_heading, R.drawable.ic_heading, MarkdownSource::isHeading, MarkdownSource::withHeading),
    MarkdownTool(R.string.tool_outdent, R.drawable.ic_outdent, use = MarkdownSource::outdented),
    MarkdownTool(R.string.tool_indent, R.drawable.ic_indent, use = MarkdownSource::indented),
    MarkdownTool(R.string.tool_line_up, R.drawable.ic_up, use = MarkdownSource::movedUp),
    MarkdownTool(R.string.tool_line_down, R.drawable.ic_down, use = MarkdownSource::movedDown),
    styleTool(R.string.tool_bold, R.drawable.ic_bold, InlineMarkdown.BOLD),
    styleTool(R.string.tool_italic, R.drawable.ic_italic, InlineMarkdown.ITALIC),
)

private fun styleTool(@StringRes label: Int, @DrawableRes icon: Int, width: Int) =
    MarkdownTool(label, icon, isOn = { it.hasStyle(width) }, use = { it.withStyle(width) })

/** Buttons to undo and redo changes to a text. */
@Composable
fun UndoButtons(field: TextFieldState) {
    val undo = field.undoState
    ToolButton(R.string.undo, R.drawable.ic_undo, undo.canUndo, onClick = undo::undo)
    ToolButton(R.string.redo, R.drawable.ic_redo, undo.canRedo, onClick = undo::redo)
}

/**
 * Buttons that write markdown, so that nobody has to look for the characters on the keyboard.
 *
 * Args:
 *   field: The text to change.
 */
@Composable
fun MarkdownToolbar(field: TextFieldState) {
    val text = field.text.toString()
    val selection = field.selection
    val source = remember(text, selection) { MarkdownSource(text, selection.min, selection.max) }
    val results = remember(source) { TOOLS.map { it.use(source) to it.isOn?.invoke(source) } }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
            TOOLS.zip(results).forEach { (tool, result) ->
                val (changed, isOn) = result
                ToolButton(tool.label, tool.icon, changed != null, isOn) {
                    if (changed != null) field.edit { changeTo(changed) }
                }
            }
        }
    }
}

/** An icon that shows its name after a long press. It is a switch with a filled background unless [isOn] is null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolButton(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    isEnabled: Boolean,
    isOn: Boolean? = null,
    onClick: () -> Unit,
) {
    val name = stringResource(label)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(name) } },
        state = rememberTooltipState(),
    ) {
        if (isOn == null) {
            IconButton(onClick, enabled = isEnabled) { Icon(painterResource(icon), contentDescription = name) }
        } else {
            IconToggleButton(
                isOn,
                onCheckedChange = { onClick() },
                // Screen readers would call it a checkbox otherwise, which is also the name of one of the buttons
                Modifier.semantics { role = Role.Switch },
                isEnabled,
                IconButtonDefaults.iconToggleButtonColors(
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(painterResource(icon), contentDescription = name)
            }
        }
    }
}

/** Starts the next item when someone presses Enter in a list. */
object ContinueLists : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val source = MarkdownSource(asCharSequence().toString(), selection.min, selection.max)
        source.continuedAfterEnter(before = originalText.toString())?.let { changeTo(it) }
    }
}

/** Replaces only the part of the text that is different, so that undoing it is one small step. */
private fun TextFieldBuffer.changeTo(source: MarkdownSource) {
    val old = asCharSequence().toString()
    val prefix = old.commonPrefixWith(source.text).length
    val suffix = old.drop(prefix).commonSuffixWith(source.text.drop(prefix)).length
    replace(prefix, old.length - suffix, source.text.substring(prefix, source.text.length - suffix))
    selection = TextRange(source.start, source.end)
}
