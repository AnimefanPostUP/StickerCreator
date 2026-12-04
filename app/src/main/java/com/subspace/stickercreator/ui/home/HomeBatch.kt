package com.subspace.stickercreator.ui.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.data.AppSettings
import com.subspace.stickercreator.data.EditSettings
import com.subspace.stickercreator.data.ProjectStore
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.image.StickerExport
import com.subspace.stickercreator.ui.common.ExportSettings
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

/** What a batch export writes: the finished stickers (images) or project files (.zip). */
internal enum class BatchKind(val title: String, val noun: String) {
    STICKERS("Export stickers", "sticker"),
    PROJECTS("Export project files", "project file"),
}

/** One project to export. */
internal class BatchEntry(val dir: File, val title: String, val createdAt: Long)

/** A choice of what to export: [key] stays the same while the dialog is open. */
internal class BatchScope(val key: String, val label: String, val entries: List<BatchEntry>)

/** A running / finished batch export. */
internal data class BatchProgress(
    val kind: BatchKind,
    val total: Int,
    val done: Int = 0,
    val current: String = "",
    val failures: List<String> = emptyList(),
    val finished: Boolean = false,
    val cancelled: Boolean = false,
    val location: String = "",
)

private const val TREE_KEY = "exportTree"

/** The export folder picked last time, if the app may still write there. */
internal fun savedExportTree(ctx: Context): Uri? {
    val s = ctx.getSharedPreferences("home", Context.MODE_PRIVATE).getString(TREE_KEY, null) ?: return null
    val uri = Uri.parse(s)
    return uri.takeIf { u -> ctx.contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission } }
}

/** Keeps the app's access to the picked export folder (also after a restart) and remembers it. */
internal fun rememberExportTree(ctx: Context, uri: Uri) {
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    runCatching { ctx.contentResolver.takePersistableUriPermission(uri, flags) }
    val prefs = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)
    // the earlier folder is not needed any more
    prefs.getString(TREE_KEY, null)?.let(Uri::parse)?.takeIf { it != uri }?.let { old ->
        runCatching { ctx.contentResolver.releasePersistableUriPermission(old, flags) }
    }
    prefs.edit().putString(TREE_KEY, uri.toString()).apply()
}

/**
 * Writes every entry into the folder [tree], one after another, and returns the failures
 * ("name: reason"). Stickers are saved with the saving settings [s]. Cancellable between projects.
 */
internal suspend fun runBatch(
    ctx: Context,
    kind: BatchKind,
    entries: List<BatchEntry>,
    tree: Uri,
    s: AppSettings,
    autoPreset: EditSettings?,
    onProgress: (done: Int, current: String, failures: List<String>) -> Unit,
): List<String> {
    val failures = ArrayList<String>()
    entries.forEachIndexed { i, e ->
        coroutineContext.ensureActive()
        val name = e.title.ifEmpty { StickerExport.fileName("", e.createdAt) }
        onProgress(i, name, failures.toList())
        runCatching {
            when (kind) {
                BatchKind.STICKERS -> {
                    val bmp = StickerExport.renderProject(e.dir, s, autoPreset)
                    val f = s.exportFormat
                    val uri = StickerExport.createInTree(ctx, tree, "${StickerExport.fileName(e.title, e.createdAt)}.${f.ext}", f.mime)
                    try {
                        BitmapIO.writeTo(ctx, bmp, uri, f, s.exportQuality)
                    } catch (t: Throwable) {
                        runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
                        throw t
                    }
                }
                BatchKind.PROJECTS -> {
                    val uri = StickerExport.createInTree(ctx, tree, ProjectStore.archiveName(e.title, e.dir.name), "application/zip")
                    try {
                        ProjectStore.exportArchive(ctx, e.dir, uri)
                    } catch (t: Throwable) {
                        runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
                        throw t
                    }
                }
            }
        }.onFailure { t ->
            if (t is kotlinx.coroutines.CancellationException) throw t
            failures += "$name: ${t.message ?: t.javaClass.simpleName}"
        }
    }
    onProgress(entries.size, "", failures.toList())
    return failures
}

/**
 * Choosing what to export ([scopes], [initial] preselected), where to ([treeLabel], picked with
 * [onPickTree]; needed before exporting) and, for stickers, the saving settings (the same ones
 * as the editor's Save).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BatchExportDialog(
    kind: BatchKind,
    scopes: List<BatchScope>,
    initial: String,
    settings: AppSettings,
    appPrefs: AppPrefs,
    treeLabel: String?,
    onPickTree: () -> Unit,
    onCancel: () -> Unit,
    onStart: (BatchScope) -> Unit,
) {
    var key by remember { mutableStateOf(initial) }
    val scope = scopes.find { it.key == key } ?: scopes.first()
    val n = scope.entries.size
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(kind.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Projects", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    scopes.forEach { s ->
                        FilterChip(
                            selected = s.key == scope.key,
                            onClick = { key = s.key },
                            label = { Text("${s.label} (${s.entries.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                Spacer(Modifier.size(8.dp))
                Text("Save to", style = MaterialTheme.typography.labelLarge)
                OutlinedButton(onClick = onPickTree, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Icon(if (treeLabel == null) Icons.Filled.FolderOpen else Icons.Filled.Folder, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        treeLabel ?: "Choose a folder…", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (treeLabel != null) Text("Change", fontSize = 12.sp)
                }
                if (treeLabel == null) Text(
                    "Choose where the files go first. All of them are saved into that folder.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (kind == BatchKind.STICKERS) {
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    Text("Every sticker is saved with these settings", style = MaterialTheme.typography.labelLarge)
                    ExportSettings(settings, appPrefs, heading = false)
                } else Text(
                    "Each project is saved as its own project file (.zip): shots, edits and selection. " +
                        "Open them again with Import project files.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(scope) }, enabled = treeLabel != null && n > 0) {
                Text(if (n == 1) "Export 1 ${kind.noun}" else "Export $n ${kind.noun}s")
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** Progress of a batch export, then its result. */
@Composable
internal fun BatchProgressDialog(p: BatchProgress, onCancel: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (p.finished) onClose() },
        title = {
            Text(
                when {
                    !p.finished -> p.kind.title + "…"
                    p.cancelled -> "Export stopped"
                    p.failures.isEmpty() -> "Export done"
                    else -> "Export done, with problems"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val ok = p.done - p.failures.size
                if (!p.finished) {
                    Text(
                        if (p.cancelled) "Stopping after the current one…" else "${p.done + 1} of ${p.total}: ${p.current}",
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    LinearProgressIndicator(
                        progress = { if (p.total == 0) 0f else p.done.toFloat() / p.total },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    )
                    Text("Saving to ${p.location}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        (if (ok == 1) "1 ${p.kind.noun}" else "$ok ${p.kind.noun}s") + " saved to ${p.location}." +
                            (if (p.cancelled) " Stopped before the rest." else ""),
                    )
                    if (p.failures.isNotEmpty()) {
                        Text(
                            "Failed (${p.failures.size}):", fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                        )
                        p.failures.forEach { Text(it, fontSize = 12.sp) }
                    }
                }
            }
        },
        confirmButton = {
            if (p.finished) TextButton(onClick = onClose) { Text("OK") }
            else TextButton(onClick = onCancel, enabled = !p.cancelled) { Text("Stop") }
        },
    )
}
