package com.subspace.stickercreator.ui.editor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddToPhotos
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.North
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.CutElement
import com.subspace.stickercreator.data.SelectMode
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.ui.common.SectionDivider

/** Cutout tab, elements: which element the lasso works on, and whether outlines are shown (UI state). */
internal class ElementState {
    /** The element tools are open (instead of the mask settings). */
    var active by mutableStateOf(false)
    var selected by mutableStateOf<Long?>(null)
    var showOutlines by mutableStateOf(true)
    /** Up tool: a tap sets which way is up for the selected element (the canvas sees a tap tool). */
    var up by mutableStateOf(false)
    /** Lasso or Tap; mode = add / remove. */
    val tools = ToolState(SelectTool.LASSO).apply { smart = false }
}

private val ELEMENT_COLORS = listOf(
    Color(0xFFFF6D00), Color(0xFF2979FF), Color(0xFFD500F9), Color(0xFF00BFA5), Color(0xFFFFC400), Color(0xFFFF1744),
)

/** Color of the element at list position [index] (outline and list dot). */
internal fun elementColor(index: Int): Color = ELEMENT_COLORS[index % ELEMENT_COLORS.size]

/**
 * Elements: mark each object in the photo with lasso loops (add / remove / reset), then make a
 * project of its own from it, with this project's settings.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ElementsPanel(
    ui: EditorViewModel.Ui,
    st: ElementState,
    vm: EditorViewModel,
    onOpenProject: (String) -> Unit,
) {
    val elements = ui.doc.elements
    val selected = elements.firstOrNull { it.id == st.selected }
    val busy = ui.creatingElements.isNotEmpty()
    var renaming by remember { mutableStateOf<CutElement?>(null) }
    val tools = st.tools

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        listOf(SelectMode.ADD, SelectMode.SUBTRACT).forEach { m ->
            ToolButton(m.icon, m.label, tools.mode == m && !st.up, m.tint) { tools.mode = m; st.up = false }
        }
        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(32.dp).background(MaterialTheme.colorScheme.outlineVariant))
        listOf(SelectTool.LASSO, SelectTool.AUTO).forEach { t ->
            ToolButton(t.icon, t.label, tools.tool == t && !st.up) { tools.tool = t; tools.stroke.clear(); st.up = false }
        }
        // which way is up: taps (the canvas runs the tap tool), the lasso choice is kept
        ToolButton(Icons.Filled.North, "Up", st.up, Color(0xFF2962FF)) { st.up = !st.up; tools.stroke.clear() }
        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(32.dp).background(MaterialTheme.colorScheme.outlineVariant))
        ToolButton(
            if (st.showOutlines) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, "Outlines", st.showOutlines,
        ) { st.showOutlines = !st.showOutlines }
        ToolButton(Icons.Filled.Add, "New", false) {
            st.selected = vm.newElement()
            tools.mode = SelectMode.ADD
        }
        Spacer(Modifier.weight(1f).widthIn(min = 4.dp))
        ResetSelectionButton(selected?.shapes?.size ?: 0) { selected?.let { vm.resetElement(it.id) } }
    }
    if (st.up) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (selected == null) "Tap where up should be: the element whose center is nearest gets the arrow."
                else "Tap where up should be for “${selected.name}”: the arrow from its center points there, " +
                    "saving it on its own (and its project) turns it so the arrow points up.",
                fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(vertical = 2.dp),
            )
            TextButton(onClick = { selected?.let { vm.resetElementRotation(it.id) } }, enabled = selected?.rotation != null) {
                Text("No rotation", fontSize = 12.sp)
            }
        }
    }
    val tap = tools.tool == SelectTool.AUTO
    val how = if (tap) "Tap a drawing" else "Draw a loop around an object"
    if (!st.up) Text(
        when {
            elements.isEmpty() -> "$how to make it an element; Add / Remove change the selected one."
            selected == null -> "$how to start a new element, or select one below to change it."
            tools.mode == SelectMode.ADD -> (if (tap) "Tap drawings" else "Draw loops") + " to add them to “${selected.name}”. Reset removes its loops."
            else -> (if (tap) "Tap drawings" else "Draw loops") + " to cut them away from “${selected.name}”. Reset removes its loops."
        } + (if (tap) " Tap finds the drawing like the Select tab's Tap (Cutout settings)." else "") + " Two fingers pan and zoom.",
        fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp),
    )
    SectionDivider()
    elements.forEachIndexed { i, e ->
        val sel = e.id == st.selected
        val creating = e.id in ui.creatingElements
        val empty = ui.elementShapes[e.id]?.bounds == null
        Row(
            Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp))
                .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .combinedClickable(
                    onClick = { st.selected = if (sel) null else e.id },
                    onLongClick = { renaming = e },
                )
                .padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(12.dp).clip(CircleShape).background(elementColor(i))
                    .border(if (sel) 2.dp else 0.dp, MaterialTheme.colorScheme.onSecondaryContainer, CircleShape),
            )
            Text(
                e.name + (if (empty) " (empty)" else "") + (e.rotation?.let { "  ↑ %.0f°".format(it) } ?: ""),
                Modifier.weight(1f).padding(start = 8.dp),
                fontSize = 13.sp, maxLines = 1,
                fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal,
            )
            if (creating) {
                CircularProgressIndicator(Modifier.padding(horizontal = 12.dp).size(20.dp), strokeWidth = 2.dp)
            } else {
                e.projectId?.takeIf(vm::projectExists)?.let { pid ->
                    IconButton(onClick = { onOpenProject(pid) }, enabled = !busy) {
                        Icon(Icons.Filled.OpenInNew, "Open its project", Modifier.size(20.dp))
                    }
                }
                IconButton(onClick = { vm.createElementProjects(listOf(e.id)) }, enabled = !busy && !empty) {
                    Icon(Icons.Filled.AddToPhotos, "Create a project from it", Modifier.size(20.dp))
                }
            }
            IconButton(
                onClick = {
                    vm.deleteElement(e.id)
                    if (sel) st.selected = null
                },
                enabled = !creating,
            ) { Icon(Icons.Filled.Delete, "Delete element", Modifier.size(20.dp)) }
        }
    }
    val ready = elements.filter { ui.elementShapes[it.id]?.bounds != null }
    if (elements.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.createElementProjects(ready.map { it.id }) },
                enabled = !busy && ready.isNotEmpty(),
                modifier = Modifier.height(34.dp),
            ) {
                Icon(Icons.Filled.AddToPhotos, null, Modifier.size(16.dp))
                Text(" Create all (${ready.size})", fontSize = 12.sp)
            }
            Text(
                "Each becomes a project of its own: the photo cut to the element, with this project's settings. " +
                    "Hold an element to rename it.",
                fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }

    renaming?.let { e ->
        var name by remember(e.id) { mutableStateOf(e.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename element") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.renameElement(e.id, name); renaming = null }, enabled = name.isNotBlank()) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
}
