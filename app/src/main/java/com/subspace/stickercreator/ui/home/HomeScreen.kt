package com.subspace.stickercreator.ui.home

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import android.widget.Toast
import com.subspace.stickercreator.scan.VideoStacker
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
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.ui.common.CameraProbe
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.scan.ProjectManifest
import kotlinx.coroutines.Dispatchers
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.font.FontWeight
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.data.PresetRepository
import com.subspace.stickercreator.ui.common.GeneralSettings
import com.subspace.stickercreator.ui.common.HoverPanel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

private class ProjectItem(val dir: File, val manifest: ProjectManifest, val thumb: Bitmap?)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
    val prefs = remember { ctx.getSharedPreferences("home", Context.MODE_PRIVATE) }
    var probeResult by remember { mutableStateOf<String?>(null) }
    // video import: picked video -> settings dialog -> progress
    var videoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var videoProgress by remember { mutableStateOf<Pair<Float, String>?>(null) }
    val burstPrefs = remember { ctx.getSharedPreferences("burst", Context.MODE_PRIVATE) }
    var videoFrames by remember { mutableIntStateOf(burstPrefs.getInt("videoFrames", 20)) }
    var videoUpscale by remember { mutableIntStateOf(burstPrefs.getInt("upscale", 2).coerceIn(2, 4)) }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) videoUri = uri
    }
    var grid by remember { mutableStateOf(prefs.getBoolean("grid", false)) }
    // app-wide settings (editor resolution, saving, preset for new projects)
    var settingsOpen by remember { mutableStateOf(false) }
    val appPrefs = remember { AppPrefs.get(ctx) }
    val appSettings by appPrefs.settings.collectAsState()
    val presetRepo = remember(settingsOpen) { PresetRepository(ctx) } // re-read: presets change in the editor
    val presets by presetRepo.presets.collectAsState()
    BackHandler(enabled = settingsOpen) { settingsOpen = false }

    LaunchedEffect(reload) {
        projects = withContext(Dispatchers.IO) {
            Project.list(WorkFiles.projectsDir(ctx)).map { (dir, m) ->
                val f = File(dir, Project.PREVIEW)
                ProjectItem(dir, m, if (f.exists()) runCatching { BitmapIO.decode(f, 360) }.getOrNull() else null)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // long-press: hidden camera access test (debug)
                    Text(
                        "Sticker Creator",
                        Modifier.combinedClickable(onClick = {}, onLongClick = {
                            scope.launch {
                                probeResult = "Testing cameras…"
                                probeResult = runCatching { CameraProbe.run(ctx) }.getOrElse { "Probe failed: ${it.message}" }
                            }
                        }),
                    )
                },
                actions = {
                    IconButton(onClick = { settingsOpen = !settingsOpen }) { Icon(Icons.Filled.Settings, "Settings") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            val full: (LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(span = full) {
                    ActionCard(Icons.Filled.PhotoCamera, "Photo", "One photo (lens + angle corrected), then cut out and edit. You can add more shots later.", onQuickPhoto)
                }
                item(span = full) {
                    ActionCard(Icons.Filled.PhotoLibrary, "Import from gallery", "Edit a photo you already took.") {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
                item(span = full) {
                    ActionCard(
                        Icons.Filled.Videocam, "Video (assemble from frames)",
                        "Pick a short, steady video of the drawing: the sharpest frames are aligned and merged " +
                            "into one sharper, less noisy picture.",
                    ) {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                }
                item(span = full) {
                    ActionCard(
                        Icons.Filled.BurstMode, "Detail burst (high resolution)",
                        "Hold still while a fast series of frames is taken; they are merged into one sharper, " +
                            "higher-resolution, low-noise picture. Remove glare afterwards from the editor.",
                        onBurst,
                    )
                }
                item(span = full) {
                    ActionCard(
                        Icons.Filled.AutoAwesomeMotion, "Remove glare (multiple lights)",
                        "Reference shot first, then shots with the light or angle changed. Wherever the reference " +
                            "shows a reflection, the clean shots replace it.",
                        onScan,
                    )
                }
                if (projects.isNotEmpty()) {
                    item(span = full) {
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Projects", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { grid = !grid; prefs.edit().putBoolean("grid", grid).apply() }) {
                                if (grid) Icon(Icons.AutoMirrored.Filled.ViewList, "Show as list")
                                else Icon(Icons.Filled.GridView, "Show as grid")
                            }
                        }
                    }
                    if (grid) {
                        items(projects, key = { it.dir.name }) { p ->
                            Box(
                                Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .combinedClickable(
                                        onClick = { onOpenProject(p.dir.name) },
                                        onLongClick = { confirmDelete = p },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                p.thumb?.let {
                                    Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp))
                                }
                            }
                        }
                    } else {
                        items(projects, key = { it.dir.name }, span = { GridItemSpan(maxLineSpan) }) { p ->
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
                }
                item(span = full) { Spacer(Modifier.padding(8.dp)) }
            }
            HoverPanel(
                visible = settingsOpen,
                onClose = { settingsOpen = false },
                modifier = Modifier.align(Alignment.BottomCenter),
                maxContentHeight = 460.dp,
                header = { Text("Settings", fontSize = 16.sp, fontWeight = FontWeight.Medium) },
            ) { GeneralSettings(appSettings, appPrefs, presets) }
            if (importing) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }

    videoUri?.let { uri ->
        if (videoProgress == null) {
            AlertDialog(
                onDismissRequest = { videoUri = null },
                title = { Text("Assemble from video") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Frames to merge", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in listOf(10, 20, 30, 45)) {
                                FilterChip(selected = videoFrames == n, onClick = { videoFrames = n }, label = { Text("$n") })
                            }
                        }
                        Text("Upscale", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in 2..4) {
                                FilterChip(selected = videoUpscale == n, onClick = { videoUpscale = n }, label = { Text("x$n") })
                            }
                        }
                        Text(
                            "The sharpest frames of the whole clip are used. Best: hold the phone still over the " +
                                "drawing for a few seconds; 4K video gives the most detail.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        burstPrefs.edit().putInt("videoFrames", videoFrames).apply()
                        videoProgress = 0f to "Opening video…"
                        scope.launch {
                            val result = runCatching {
                                VideoStacker.import(ctx, uri, videoFrames, videoUpscale) { f, m -> videoProgress = f to m }
                            }
                            videoProgress = null
                            videoUri = null
                            result.onSuccess {
                                Toast.makeText(ctx, it.message, Toast.LENGTH_LONG).show()
                                onImported(it.projectId)
                            }.onFailure {
                                Toast.makeText(ctx, "Video import failed: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }) { Text("Start") }
                },
                dismissButton = { TextButton(onClick = { videoUri = null }) { Text("Cancel") } },
            )
        }
    }
    videoProgress?.let { (f, m) ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Assembling picture") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                    Text(m, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {},
        )
    }

    probeResult?.let { r ->
        AlertDialog(
            onDismissRequest = { probeResult = null },
            title = { Text("Camera access test") },
            text = { Text(r, fontSize = 12.sp) },
            confirmButton = { TextButton(onClick = { probeResult = null }) { Text("OK") } },
        )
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
