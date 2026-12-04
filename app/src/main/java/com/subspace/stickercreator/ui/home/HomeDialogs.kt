package com.subspace.stickercreator.ui.home

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val GITHUB_URL = "https://github.com/AnimefanPostUP/StickerCreator"
private const val ISSUES_URL = "$GITHUB_URL/issues"

private class Faq(val q: String, val a: String)

private val FAQ = listOf(
    Faq(
        "The camera stays black or does not open",
        "Allow the camera in Android Settings › Apps › Sticker Creator › Permissions. Close other apps " +
            "that use the camera (video calls, other camera apps) and open the capture screen again.",
    ),
    Faq(
        "The picture is skewed / the angle correction is off",
        "The angle is corrected with the phone's motion sensors. On the camera screen, run the leveling " +
            "calibration once with the phone lying on a flat table. Hold the phone roughly parallel to the paper.",
    ),
    Faq(
        "There is glare or a reflection on the drawing",
        "Open the project and tap the camera-plus button in the editor: take one or two more shots with the " +
            "light from another side. They are merged and the glare is removed.",
    ),
    Faq(
        "Parts of the drawing are missing from the cutout",
        "Use the Select tab: Tap, Lasso, Polygon or Brush with \"Add\" brings missing parts back, \"Remove\" " +
            "takes parts away. Bridging gaps in the Cutout tab helps when the outline is not closed.",
    ),
    Faq(
        "Where are my stickers saved?",
        "In Pictures/StickerCreator on the phone (they show up in the gallery). \"Share\" in the Save " +
            "dialog sends the sticker to another app without saving it to the gallery.",
    ),
    Faq(
        "Saving failed or the sticker is smaller than set",
        "Very large stickers can need more memory than the phone allows: the app then retries smaller. " +
            "Choose a smaller width in the Save dialog, or close other apps and try again.",
    ),
    Faq(
        "Video import failed or looks blurry",
        "Use a short, steady video (a few seconds, phone held still over the drawing). Shaky frames are " +
            "skipped; if too few are left, the import fails. 4K video gives the most detail.",
    ),
    Faq(
        "How do I move a project to another phone or back it up?",
        "Long-press the project › \"Save project file\". On the other phone: the box button at the top right " +
            "(between ? and the gear). " +
            "All shots, edits and the selection are kept.",
    ),
    Faq(
        "How do I rename a project or put it into a folder?",
        "Long-press the project and let go (or tap ⋮ in the list view): Rename, Move to folder. Or long-press " +
            "and drag it: drop it on a folder tile or on one of the folders in the bar at the top. Create folders " +
            "with the folder button in the Folders view; long-press a folder to rename or remove it, or to give " +
            "it a picture and a color (Icon & color). \"All\" lists every project, whatever folder it is in.",
    ),
    Faq(
        "How do I move or delete several projects at once?",
        "Tap the checklist button next to Folders / All (or hold a project › Select), then tap projects. " +
            "The bar at the top moves or deletes them all; " +
            "dragging one of the selected projects moves the whole selection. Deleting several projects asks " +
            "you to type \"YES Delete\" first.",
    ),
)

@Composable
fun HelpDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    fun open(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Help") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Common problems", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.padding(top = 4.dp))
                FAQ.forEachIndexed { i, f ->
                    if (i > 0) HorizontalDivider()
                    FaqItem(f)
                }
                Spacer(Modifier.padding(top = 12.dp))
                Text(
                    "Something else? The source code, updates and the issue tracker are on GitHub.",
                    fontSize = 12.sp, lineHeight = 15.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { open(GITHUB_URL) }) {
                        Icon(Icons.Filled.Code, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("GitHub")
                    }
                    TextButton(onClick = { open(ISSUES_URL) }) { Text("Report a problem") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun FaqItem(f: Faq) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.q, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, Modifier.size(20.dp))
        }
        AnimatedVisibility(open) {
            Text(f.a, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** One-line text input (rename, new folder). [validate] returns an error to show, or null. */
@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    label: String,
    confirm: String,
    onDismiss: () -> Unit,
    allowEmpty: Boolean = false,
    validate: (String) -> String? = { null },
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val error = validate(text.trim())
    val ok = error == null && (allowEmpty || text.isNotBlank())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(label) }, singleLine = true,
                isError = error != null, supportingText = error?.let { { Text(it) } },
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = ok) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Choose a folder for a project (null = no folder), or ask for a new one. */
@Composable
fun MoveToFolderDialog(
    folders: List<String>,
    current: String?,
    count: Int = 1,
    onDismiss: () -> Unit,
    onNewFolder: () -> Unit,
    onMove: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count == 1) "Move to folder" else "Move $count projects to") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FolderRow(Icons.Filled.FolderOff, "No folder", current == null) { onMove(null) }
                folders.forEach { f -> FolderRow(Icons.Filled.Folder, f, current == f) { onMove(f) } }
                FolderRow(Icons.Filled.Add, "New folder…", false, onNewFolder)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FolderRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(name, modifier = Modifier.weight(1f), fontWeight = if (selected) FontWeight.Bold else null)
        if (selected) Icon(Icons.Filled.Check, "Current", tint = MaterialTheme.colorScheme.primary)
    }
}
