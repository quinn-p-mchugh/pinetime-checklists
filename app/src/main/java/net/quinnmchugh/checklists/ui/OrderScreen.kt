package net.quinnmchugh.checklists.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.ListOrder
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Chooses the order of the lists.
 *
 * Args:
 *   lists: The names of the lists in their current order.
 *   order: The current choice.
 *   onChange: Takes the new choice.
 *   onBack: Leaves the screen.
 */
@Composable
fun OrderScreen(lists: List<String>, order: ListOrder, onChange: (ListOrder) -> Unit, onBack: () -> Unit) {
    // Follows the finger. The choice is saved when the finger lets go.
    var names by remember(lists) { mutableStateOf(lists) }
    val scroll = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(scroll) { from, to ->
        names = names.moved(names.indexOf(from.key), names.indexOf(to.key))
    }

    fun move(from: Int, to: Int) {
        names = names.moved(from, to)
        onChange(ListOrder(isManual = true, names))
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.list_order), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).readableWidth()) {
            Text(
                stringResource(R.string.order_on_watch),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            Column(Modifier.selectableGroup()) {
                OrderChoice(R.string.a_to_z, !order.isManual) { onChange(order.copy(isManual = false)) }
                OrderChoice(R.string.my_order, order.isManual) {
                    val manual = order.copy(isManual = true)
                    onChange(manual.copy(names = manual.sort(lists)))
                }
            }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f), scroll, PaddingValues(vertical = 8.dp)) {
                itemsIndexed(names, key = { _, name -> name }) { index, name ->
                    ReorderableItem(reorder, key = name) { isDragging ->
                        Surface(shadowElevation = if (isDragging) 4.dp else 0.dp) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                if (order.isManual && names.size > 1) {
                                    val moves = listOf(
                                        R.string.move_to_top to 0,
                                        R.string.move_up to index - 1,
                                        R.string.move_down to index + 1,
                                    ).filter { (_, target) -> target in names.indices && target != index }
                                    MoveHandle(
                                        name,
                                        moves.map { (label, target) -> label to { move(index, target) } },
                                        Modifier.draggableHandle(
                                            onDragStopped = { onChange(ListOrder(isManual = true, names)) },
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun List<String>.moved(from: Int, to: Int): List<String> =
    if (from in indices && to in indices) toMutableList().apply { add(to, removeAt(from)) } else this

@Composable
private fun OrderChoice(@StringRes label: Int, isSelected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(isSelected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The whole row reacts to touch
        RadioButton(isSelected, onClick = null)
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
    }
}
