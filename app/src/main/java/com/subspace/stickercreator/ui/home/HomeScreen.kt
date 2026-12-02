package com.subspace.stickercreator.ui.home

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.scan.ProjectManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

private class ProjectItem(val dir: File, val manifest: ProjectManifest, val thumb: Bitmap?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onQuickPhoto: () -> Unit,
    onOpenProject: (String) -> Unit,
    onImported: (String) -> Unit,
    onScan: () -> Unit,
    onBurst: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf<List<ProjectItem>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ProjectItem?>(null) }

    LaunchedEffect(reload) {
        projects = withContext(Dispatchers.IO) {
            Project.list(WorkFiles.projectsDir(ctx)).map { (dir, m) ->
                val f = File(dir, Project.PREVIEW)
                ProjectItem(dir, m, if (f.exists()) runCatching { BitmapIO.decode(f, 240) }.getOrNull() else null)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            val id = withContext(Dispatchers.Default) {
                val file = WorkFiles.importUri(ctx, uri)
                val bmp = BitmapIO.decode(file, Project.PROJECT_MAX)
                file.delete()
                Project.create(WorkFiles.projectsDir(ctx)).use { p ->
                    p.setReferenceFromImage(bmp)
                    p.manifest.id
                }
            }
            importing = false
            onImported(id)
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Sticker Creator") }) }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    ActionCard(Icons.Filled.PhotoCamera, "Photo", "One photo (lens + angle corrected), then cut out and edit. You can add more shots later.", onQuickPhoto)
                }
                item {
                    ActionCard(Icons.Filled.PhotoLibrary, "Import from gallery", "Edit a photo you already took.") {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
                item {
                    ActionCard(
                        Icons.Filled.BurstMode, "Detail burst (high resolution)",
                        "Hold still while a fast series of frames is taken; they are merged into one sharper, " +
                            "higher-resolution, low-noise picture. Remove glare afterwards from the editor.",
                        onBurst,
                    )
                }
                item {
                    ActionCard(
                        Icons.Filled.AutoAwesomeMotion, "Remove glare (multiple lights)",
                        "Reference shot first, then shots with the light or angle changed. Wherever the reference " +
                            "shows a reflection, the clean shots replace it.",
                        onScan,
                    )
                }
                if (projects.isNotEmpty()) {
                    item { Text("Projects", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp)) }
                    items(projects, key = { it.dir.name }) { p ->
                        Card(Modifier.fillMaxWidth().clickable { onOpenProject(p.dir.name) }) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                p.thumb?.let {
                                    Image(
                                        it.asImageBitmap(), null, contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.manifest.createdAt)))
                                    Text("${p.manifest.frames.size + 1} shots", style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = { confirmDelete = p }) { Icon(Icons.Filled.Delete, "Delete") }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.padding(8.dp)) }
            }
            if (importing) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }

    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete project?") },
            text = { Text("All shots, edits and backups of this project will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    p.dir.deleteRecursively()
                    confirmDelete = null
                    reload++
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ActionCard(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
