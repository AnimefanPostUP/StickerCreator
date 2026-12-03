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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.automirrored.filled.HelpOutline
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
    // project layout: 1 = list, 3 / 4 / 5 = grid columns (the button cycles through them)
    var columns by remember {
        mutableIntStateOf(prefs.getInt("columns", if (prefs.getBoolean("grid", false)) 3 else 1).let { if (it in COLUMN_MODES) it else 1 })
    }
    // "new sticker" panel hanging from the top; slid up it is just the "Scan New" button
    var newOpen by remember { mutableStateOf(prefs.getBoolean("newOpen", true)) }
    fun setNewOpen(v: Boolean) { newOpen = v; prefs.edit().putBoolean("newOpen", v).apply() }
    var help by remember { mutableStateOf<HelpTopic?>(null) }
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

    // open panel: the bar takes the panel's color, so both read as one sheet hanging from the top
    val barColor by animateColorAsState(
        if (newOpen) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface, label = "bar",
    )
    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor, scrolledContainerColor = barColor),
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
            Column(Modifier.fillMaxSize()) {
                TopDropPanel(open = newOpen, onOpenChange = ::setNewOpen) {
                    SectionTitle("Capture") { help = HelpTopic.CAPTURE }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModeButton(Icons.Filled.PhotoCamera, "Single", "One photo", Modifier.weight(1f), onQuickPhoto)
                        ModeButton(Icons.Filled.BurstMode, "Multi", "Burst, merged", Modifier.weight(1f), onBurst)
                    }
                    SectionTitle("Import") { help = HelpTopic.IMPORT }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModeButton(Icons.Filled.PhotoLibrary, "Gallery", "A photo", Modifier.weight(1f)) {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        ModeButton(Icons.Filled.Videocam, "Video", "Frames, merged", Modifier.weight(1f)) {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }
                    }
                }
                if (projects.isNotEmpty()) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Projects", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            columns = COLUMN_MODES[(COLUMN_MODES.indexOf(columns) + 1) % COLUMN_MODES.size]
                            prefs.edit().putInt("columns", columns).apply()
                        }) {
                            if (columns == 1) Icon(Icons.AutoMirrored.Filled.ViewList, "List – tap for grid")
                            else Box(contentAlignment = Alignment.BottomEnd) {
                                Icon(Icons.Filled.GridView, "$columns columns – tap for more")
                                Text(
                                    "$columns", fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.offset(x = 4.dp, y = 4.dp)
                                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 3.dp),
                                )
                            }
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (columns >= 5) 6.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (columns >= 5) 6.dp else 10.dp),
                ) {
                    if (columns > 1) {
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
                    item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.padding(8.dp)) }
                }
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

    help?.let { t ->
        AlertDialog(
            onDismissRequest = { help = null },
            title = { Text(t.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    t.modes.forEach { m -> HelpMode(m) }
                }
            },
            confirmButton = { TextButton(onClick = { help = null }) { Text("OK") } },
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

private class HelpMode(val name: String, val text: String, val pros: List<String>, val cons: List<String>)

private enum class HelpTopic(val title: String, val modes: List<HelpMode>) {
    CAPTURE(
        "Capture",
        listOf(
            HelpMode(
                "Single",
                "Takes one photo with the camera; lens distortion and the viewing angle are corrected. " +
                    "You can add more shots to the project later (e.g. to remove glare).",
                pros = listOf("Fast: one tap", "Works handheld, also in poor light"),
                cons = listOf("Detail and noise as the camera delivers them", "Glare stays unless you add more shots"),
            ),
            HelpMode(
                "Multi",
                "Takes a fast series of frames while you hold still and merges them into one sharper, " +
                    "higher-resolution, low-noise picture. Glare can be removed afterwards in the editor.",
                pros = listOf("Most detail and the least noise", "Clean lines for large stickers"),
                cons = listOf("Hold the phone still for a moment", "Takes a little longer to process"),
            ),
        ),
    ),
    IMPORT(
        "Import",
        listOf(
            HelpMode(
                "Gallery",
                "Opens a photo you already took and starts a new project with it.",
                pros = listOf("Any existing photo", "No camera needed"),
                cons = listOf("No lens / angle correction from the capture", "Quality depends on the photo"),
            ),
            HelpMode(
                "Video",
                "Pick a short, steady video of the drawing: the sharpest frames are aligned and merged into " +
                    "one sharper, less noisy picture.",
                pros = listOf("Good detail from an ordinary video (4K is best)", "Frames with blur are skipped"),
                cons = listOf("The video must be steady", "Processing takes a while"),
            ),
        ),
    ),
}

@Composable
private fun HelpMode(m: HelpMode) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(m.name, style = MaterialTheme.typography.titleSmall)
        Text(m.text, fontSize = 12.sp, lineHeight = 15.sp)
        m.pros.forEach { Point("+", it, MaterialTheme.colorScheme.primary) }
        m.cons.forEach { Point("–", it, MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun Point(sign: String, text: String, color: androidx.compose.ui.graphics.Color) {
    Row {
        Text(sign, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color, modifier = Modifier.width(14.dp))
        Text(text, fontSize = 12.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun SectionTitle(text: String, onHelp: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 2.dp))
        IconButton(onClick = onHelp, modifier = Modifier.size(32.dp)) {
            Icon(Icons.AutoMirrored.Filled.HelpOutline, "What is this?", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ModeButton(icon: ImageVector, label: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier.clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

private val COLUMN_MODES = listOf(1, 3, 4, 5)

/**
 * Like the editor's hover panel, upside down: hangs from the top with rounded bottom corners and
 * a handle at the bottom. Slide it up (or tap the arrow) to fold it into a "Scan New" button;
 * tap or pull that button down to open it again.
 */
@Composable
private fun TopDropPanel(open: Boolean, onOpenChange: (Boolean) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val drag = remember { Animatable(0f) }
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 60.dp.toPx() }
    LaunchedEffect(open) { drag.snapTo(0f); pull.snapTo(0f) }
    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
                    .offset { IntOffset(0, drag.value.roundToInt()) }
                    .draggable(
                        rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtMost(0f)) } },
                        Orientation.Vertical,
                        onDragStopped = {
                            if (drag.value < -threshold) onOpenChange(false) else drag.animateTo(0f)
                        },
                    ),
            ) {
                Column(Modifier.padding(horizontal = 12.dp).padding(top = 10.dp)) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        content = content,
                    )
                    // handle: drag up or tap to fold
                    Box(
                        Modifier.fillMaxWidth().clickable { onOpenChange(false) }.padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.KeyboardArrowUp, "Fold up", tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
                            Box(Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = !open,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
        ) {
            Box(
                Modifier.fillMaxWidth().padding(top = 6.dp)
                    .draggable(
                        rememberDraggableState { d -> scope.launch { pull.snapTo((pull.value + d).coerceAtLeast(0f)) } },
                        Orientation.Vertical,
                        onDragStopped = {
                            if (pull.value > threshold / 2) onOpenChange(true)
                            pull.snapTo(0f)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                FilledTonalButton(onClick = { onOpenChange(true) }) {
                    Icon(Icons.Filled.KeyboardArrowDown, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Scan New")
                }
            }
        }
    }
}
