package net.quinnmchugh.checklists.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import net.quinnmchugh.checklists.R

/**
 * A handle to drag a row. Tapping it offers to move the row without dragging, because not everyone can drag.
 *
 * Args:
 *   name: What the row contains, for screen readers.
 *   moves: The label and action of each entry in the menu.
 *   modifier: Makes the handle react to dragging.
 */
@Composable
fun MoveHandle(name: String, moves: List<Pair<Int, () -> Unit>>, modifier: Modifier = Modifier) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isOpen = true }, modifier) {
            Icon(painterResource(R.drawable.ic_drag), contentDescription = stringResource(R.string.move, name))
        }
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
            moves.forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        isOpen = false
                        action()
                    },
                )
            }
        }
    }
}
