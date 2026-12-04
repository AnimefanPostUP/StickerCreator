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
import android.text.format.Formatter
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import com.subspace.stickercreator.data.ProjectMeta
import com.subspace.stickercreator.image.StickerExport
import kotlinx.coroutines.Job
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.SortByAlpha
import com.subspace.stickercreator.ui.common.tileBackground
import com.subspace.stickercreator.data.IconFrame
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.FormatColorReset
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.subspace.stickercreator.data.ProjectStore
import java.text.DateFormat
import java.util.Date

private class ProjectItem(
    val dir: File,
    val manifest: ProjectManifest,
    val thumb: Bitmap?,
    val meta: ProjectMeta,
    /** Bytes on disk (shots, edits, backups). */
    val size: Long,
    /** When its content last changed (ms), for sorting. */
    val changed: Long,
)

/** New folder ([rename] null) or rename; a new folder can take [moveProjects] right away. */
private class FolderInput(val rename: String? = null, val moveProjects: List<File> = emptyList())

/** How a folder is drawn: [color] (null = theme default) and its picture. */
internal class FolderLook(val color: Color?, val icon: Bitmap?)

/** A picture being placed into [folder]'s icon; [newSource]: not stored yet. */
private class IconEdit(val folder: String, val source: Bitmap, val initial: IconFrame?, val newSource: Boolean)

/** Order of the projects in the list. */
private enum class ProjectSort(val label: String, val icon: ImageVector, val comparator: Comparator<ProjectItem>) {
    CREATED_NEW("Newest first", Icons.Filled.CalendarMonth, compareByDescending { it.manifest.createdAt }),
    CREATED_OLD("Oldest first", Icons.Filled.CalendarMonth, compareBy { it.manifest.createdAt }),
    CHANGED("Last changed", Icons.Filled.EditCalendar, compareByDescending { it.changed }),
    TITLE("Title A–Z", Icons.Filled.SortByAlpha, compareBy<ProjectItem> { it.meta.title.isEmpty() }
        .thenBy { it.meta.title.lowercase() }.thenByDescending { it.manifest.createdAt }),
}

/** Text to type before several projects are deleted at once. */
private const val MASS_DELETE_PHRASE = "YES Delete"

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
    var helpOpen by remember { mutableStateOf(false) }
    // folders: the one shown (null = top level) and all that exist
    var folders by remember { mutableStateOf<List<String>>(emptyList()) }
    var folderLooks by remember { mutableStateOf<Map<String, FolderLook>>(emptyMap()) }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    // view: folders (top level + folder contents) or all projects in one list
    var viewAll by remember { mutableStateOf(prefs.getBoolean("viewAll", false)) }
    var sort by remember { mutableStateOf(ProjectSort.entries.find { it.name == prefs.getString("sort", null) } ?: ProjectSort.CREATED_NEW) }
    var sortMenu by remember { mutableStateOf(false) }
    fun setViewAll(v: Boolean) { viewAll = v; folder = null; prefs.edit().putBoolean("viewAll", v).apply() }
    var styling by remember { mutableStateOf<String?>(null) } // folder whose icon & color are edited
    var iconFor by remember { mutableStateOf<String?>(null) } // folder waiting for a picked picture
    var iconEdit by remember { mutableStateOf<IconEdit?>(null) } // picture being placed in the icon
    var menuFor by remember { mutableStateOf<String?>(null) } // project (dir name) with its popup open
    var folderMenu by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<ProjectItem?>(null) }
    var moving by remember { mutableStateOf<List<ProjectItem>?>(null) }
    var folderInput by remember { mutableStateOf<FolderInput?>(null) }
    var confirmDeleteFolder by remember { mutableStateOf<String?>(null) }
    var archiveFor by remember { mutableStateOf<ProjectItem?>(null) }
    // import / export menu, batch export (what, where to, progress)
    var ioMenu by remember { mutableStateOf(false) }
    var selExportMenu by remember { mutableStateOf(false) }
    var batchKind by remember { mutableStateOf<BatchKind?>(null) }
    var batchInitial by remember { mutableStateOf("all") }
    var exportTree by remember { mutableStateOf(savedExportTree(ctx)) }
    val treeLabel = remember(exportTree) { exportTree?.let { StickerExport.treeName(ctx, it) ?: "Chosen folder" } }
    var batch by remember { mutableStateOf<BatchProgress?>(null) }
    var batchJob by remember { mutableStateOf<Job?>(null) }
    // multiselect (selection mode + the selected dir names) and drag & drop onto folders
    var selecting by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    fun endSelect() { selecting = false; selection = emptySet() }
    var confirmDeleteMany by remember { mutableStateOf<List<ProjectItem>?>(null) }
    val drag = remember { DragState() }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(folder, viewAll) { endSelect() }
    fun toggle(p: ProjectItem) {
        val n = p.dir.name
        selection = if (n in selection) selection - n else selection + n
    }
    fun moveProjects(dirs: List<File>, to: String?) {
        val moving = dirs.filter { ProjectStore.meta(it).folder != to }
        moving.forEach { ProjectStore.setFolder(it, to) }
        endSelect()
        reload++
        if (moving.isNotEmpty()) {
            val what = if (moving.size == 1) "1 project" else "${moving.size} projects"
            Toast.makeText(ctx, "Moved $what to ${to ?: "Projects"}", Toast.LENGTH_SHORT).show()
        }
    }
    // app-wide settings (editor resolution, saving, preset for new projects)
    var settingsOpen by remember { mutableStateOf(false) }
    val appPrefs = remember { AppPrefs.get(ctx) }
    val appSettings by appPrefs.settings.collectAsState()
    val presetRepo = remember(settingsOpen) { PresetRepository(ctx) } // re-read: presets change in the editor
    val presets by presetRepo.presets.collectAsState()
    BackHandler(enabled = settingsOpen) { settingsOpen = false }
    BackHandler(enabled = !settingsOpen && folder != null) { folder = null }
    BackHandler(enabled = !settingsOpen && selecting) { endSelect() }

    LaunchedEffect(reload) {
        val (list, all, looks) = withContext(Dispatchers.IO) {
            val items = Project.list(WorkFiles.projectsDir(ctx)).map { (dir, m) ->
                // the finished sticker (written by the editor), else the photo
                val f = File(dir, Project.ICON).takeIf { it.exists() } ?: File(dir, Project.PREVIEW)
                ProjectItem(
                    dir, m, if (f.exists()) runCatching { BitmapIO.decode(f, 360) }.getOrNull() else null,
                    ProjectStore.meta(dir), ProjectStore.size(dir),
                    ProjectStore.lastChange(dir).takeIf { it > 0 } ?: m.createdAt,
                )
            }
            val infos = ProjectStore.folderInfos(ctx)
            val looks = infos.associate { fi ->
                fi.name to FolderLook(
                    fi.color?.let { Color(it) },
                    ProjectStore.folderIconFile(ctx, fi)?.let { runCatching { BitmapIO.decode(it, 256) }.getOrNull() },
                )
            }
            Triple(items, (infos.map { it.name } + items.mapNotNull { it.meta.folder }).distinct().sortedBy { it.lowercase() }, looks)
        }
        projects = list
        folders = all
        folderLooks = looks
        selection = selection.filterTo(HashSet()) { n -> list.any { it.dir.name == n } }
        if (folder != null && folder !in all) folder = null
    }

    // a picture for a folder's icon
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val f = iconFor
        iconFor = null
        if (uri != null && f != null) scope.launch {
            // a new picture: placed in the adjust screen first
            val r = withContext(Dispatchers.IO) { runCatching { ProjectStore.loadIconSource(ctx, uri) } }
            r.onSuccess { iconEdit = IconEdit(f, it, null, newSource = true) }
                .onFailure { Toast.makeText(ctx, "Could not use the picture: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    iconEdit?.let { e ->
        IconAdjustDialog(
            source = e.source,
            initial = e.initial,
            folderColor = folderLooks[e.folder]?.color ?: MaterialTheme.colorScheme.secondaryContainer,
            onCancel = { iconEdit = null },
        ) { frame ->
            iconEdit = null
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching { ProjectStore.setFolderIcon(ctx, e.folder, e.source, frame, e.newSource) }
                }
                r.onFailure { Toast.makeText(ctx, "Could not save the icon: ${it.message}", Toast.LENGTH_LONG).show() }
                reload++
            }
        }
    }

    // project files: save one (zip of the project folder) / open one as a new project
    val archiveSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val p = archiveFor
        archiveFor = null
        if (uri != null && p != null) scope.launch {
            importing = true
            val r = withContext(Dispatchers.IO) { runCatching { ProjectStore.exportArchive(ctx, p.dir, uri) } }
            importing = false
            Toast.makeText(ctx, r.fold({ "Project file saved" }, { "Saving failed: ${it.message}" }), Toast.LENGTH_LONG).show()
        }
    }
    // one or several project files at once, each a new project (in the open folder)
    val archivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            importing = true
            val results = withContext(Dispatchers.IO) { uris.map { runCatching { ProjectStore.importArchive(ctx, it, folder) } } }
            importing = false
            reload++
            val ok = results.count { it.isSuccess }
            val failed = results.mapNotNull { it.exceptionOrNull() }
            val msg = when {
                failed.isEmpty() -> if (ok == 1) "Project imported" else "$ok projects imported"
                ok == 0 && failed.size == 1 -> "Import failed: ${failed.first().message}"
                else -> "$ok imported, ${failed.size} failed: ${failed.first().message}"
            }
            Toast.makeText(ctx, msg, if (failed.isEmpty()) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
        }
    }
    // the folder batch exports are saved to (kept for next time)
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            rememberExportTree(ctx, uri)
            exportTree = uri
        }
    }
    fun openBatch(kind: BatchKind) {
        batchInitial = when {
            selection.isNotEmpty() -> "sel"
            folder != null && !viewAll -> "f:$folder"
            else -> "all"
        }
        batchKind = kind
    }
    fun startBatch(kind: BatchKind, chosen: BatchScope) {
        val tree = exportTree ?: return
        batchKind = null
        val s = appSettings
        val auto = s.autoPreset?.let { presetRepo.find(it)?.settings }
        batch = BatchProgress(kind, chosen.entries.size, location = treeLabel ?: "the chosen folder")
        batchJob = scope.launch {
            val failed = runCatching {
                withContext(Dispatchers.Default) {
                    runBatch(ctx, kind, chosen.entries, tree, s, auto) { d, c, f -> batch = batch?.copy(done = d, current = c, failures = f) }
                }
            }.isFailure
            batch = batch?.copy(finished = true, cancelled = failed || batch?.cancelled == true)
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
                    folder?.let { ProjectStore.setFolder(p.dir, it) }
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
    // what the list shows: everything (all view) or one level (folder view)
    val tileBg = Modifier.tileBackground(appSettings)
    val shown = (if (viewAll) projects else projects.filter { it.meta.folder == folder }).sortedWith(sort.comparator)
    val shownFolders = if (viewAll || folder != null) emptyList() else folders
    Scaffold(
        topBar = {
            if (selecting) {
                val chosen = projects.filter { it.dir.name in selection }
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    navigationIcon = { IconButton(onClick = ::endSelect) { Icon(Icons.Filled.Close, "End selection") } },
                    title = { Text(if (selection.isEmpty()) "Tap to select" else "${selection.size} selected") },
                    actions = {
                        IconButton(onClick = {
                            val all = shown.map { it.dir.name }.toSet()
                            selection = if (selection == all) emptySet() else all
                        }) { Icon(Icons.Filled.SelectAll, "Select all") }
                        Box {
                            IconButton(onClick = { selExportMenu = true }, enabled = chosen.isNotEmpty()) {
                                Icon(Icons.Filled.IosShare, "Export")
                            }
                            DropdownMenu(expanded = selExportMenu, onDismissRequest = { selExportMenu = false }) {
                                MenuItem(Icons.Filled.PhotoLibrary, "Export stickers…") { selExportMenu = false; openBatch(BatchKind.STICKERS) }
                                MenuItem(Icons.Filled.Archive, "Export project files…") { selExportMenu = false; openBatch(BatchKind.PROJECTS) }
                            }
                        }
                        IconButton(onClick = { moving = chosen }, enabled = chosen.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Filled.DriveFileMove, "Move to folder")
                        }
                        IconButton(
                            onClick = { if (chosen.size == 1) confirmDelete = chosen.first() else confirmDeleteMany = chosen },
                            enabled = chosen.isNotEmpty(),
                        ) {
                            Icon(
                                Icons.Filled.Delete, "Delete",
                                tint = if (chosen.isNotEmpty()) MaterialTheme.colorScheme.error else LocalContentColor.current,
                            )
                        }
                    },
                )
            } else TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor, scrolledContainerColor = barColor),
                title = {
                    // long-press: hidden camera access test (debug)
                    Text(
                        "Sticker Creator", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.combinedClickable(onClick = {}, onLongClick = {
                            scope.launch {
                                probeResult = "Testing cameras…"
                                probeResult = runCatching { CameraProbe.run(ctx) }.getOrElse { "Probe failed: ${it.message}" }
                            }
                        }),
                    )
                },
                actions = {
                    // the folded "new sticker" panel: its button lives here, so the list gets the room
                    AnimatedVisibility(visible = !newOpen, enter = fadeIn(), exit = fadeOut()) {
                        ScanNewButton { setNewOpen(true) }
                    }
                    IconButton(onClick = { helpOpen = true }) { Icon(Icons.AutoMirrored.Filled.HelpOutline, "Help") }
                    // project files in / out, stickers out in bulk
                    Box {
                        IconButton(onClick = { ioMenu = true }) { Icon(Icons.Filled.ImportExport, "Import / export") }
                        DropdownMenu(expanded = ioMenu, onDismissRequest = { ioMenu = false }) {
                            MenuItem(Icons.Filled.FileOpen, "Import project files…") {
                                ioMenu = false
                                archivePicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                            }
                            MenuItem(Icons.Filled.Archive, "Export project files…") { ioMenu = false; openBatch(BatchKind.PROJECTS) }
                            HorizontalDivider()
                            MenuItem(Icons.Filled.PhotoLibrary, "Export stickers…") { ioMenu = false; openBatch(BatchKind.STICKERS) }
                        }
                    }
                    IconButton(onClick = { settingsOpen = !settingsOpen }) { Icon(Icons.Filled.Settings, "Settings") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).onGloballyPositioned { rootOrigin = it.positionInWindow() }) {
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
                if (projects.isNotEmpty() || folders.isNotEmpty()) {
                    Row(
                        Modifier.padding(start = if (folder != null) 4.dp else 16.dp, end = 4.dp, top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val open = folder
                        if (open != null) {
                            // arrow + name: one big back button (up to the folders)
                            Row(
                                Modifier.weight(1f).padding(start = 4.dp, end = 8.dp).height(44.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
                                    .clickable(onClickLabel = "Back to all folders") { folder = null }
                                    .padding(end = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.padding(horizontal = 10.dp))
                                FolderGlyph(folderLooks[open], 24.dp, MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    open, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            // folder view / all projects
                            SingleChoiceSegmentedButtonRow(Modifier.weight(1f).padding(end = 4.dp)) {
                                SegmentedButton(
                                    selected = !viewAll, onClick = { setViewAll(false) },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                    icon = { SegmentedButtonDefaults.Icon(!viewAll) { Icon(Icons.Filled.Folder, null, Modifier.size(18.dp)) } },
                                ) { Text("Folders", maxLines = 1) }
                                SegmentedButton(
                                    selected = viewAll, onClick = { setViewAll(true) },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                    icon = { SegmentedButtonDefaults.Icon(viewAll) { Icon(Icons.Filled.Apps, null, Modifier.size(18.dp)) } },
                                ) { Text("All", maxLines = 1) }
                            }
                        }
                        // start multiselect
                        IconButton(onClick = { if (selecting) endSelect() else selecting = true }) {
                            Icon(
                                Icons.Filled.Checklist, "Select projects",
                                tint = if (selecting) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                            )
                        }
                        if (open == null && !viewAll) {
                            IconButton(onClick = { folderInput = FolderInput() }) { Icon(Icons.Filled.CreateNewFolder, "New folder") }
                        }
                        // sort order
                        Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort: ${sort.label}") }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                Text(
                                    "Sort projects", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                                ProjectSort.entries.forEach { o ->
                                    DropdownMenuItem(
                                        text = { Text(o.label, fontWeight = if (o == sort) FontWeight.Bold else null) },
                                        leadingIcon = { Icon(o.icon, null) },
                                        trailingIcon = { if (o == sort) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) },
                                        onClick = {
                                            sort = o
                                            sortMenu = false
                                            prefs.edit().putString("sort", o.name).apply()
                                        },
                                    )
                                }
                            }
                        }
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
                val gap = if (columns >= 5) 6.dp else 10.dp
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                    // a little room below the Folders / All bar: 1.5 x the gap between the items
                    contentPadding = PaddingValues(top = gap * 1.5f),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items(shownFolders, key = { "folder:$it" }) { f ->
                        val count = projects.count { it.meta.folder == f }
                        val target = DropTarget(f)
                        Box(Modifier.dropTarget(drag, "tile:$f", target)) {
                            FolderEntry(
                                f, count, columns, folderLooks[f], hovered = drag.active && drag.hover == target,
                                onOpen = { folder = f }, onMenu = { folderMenu = f },
                            )
                            DropdownMenu(expanded = folderMenu == f, onDismissRequest = { folderMenu = null }) {
                                MenuItem(Icons.Filled.Edit, "Rename") { folderMenu = null; folderInput = FolderInput(rename = f) }
                                MenuItem(Icons.Filled.Palette, "Icon & color") { folderMenu = null; styling = f }
                                HorizontalDivider()
                                MenuItem(Icons.Filled.FolderOff, "Remove folder", MaterialTheme.colorScheme.error) { folderMenu = null; confirmDeleteFolder = f }
                            }
                        }
                    }
                    items(shown, key = { it.dir.name }) { p ->
                        // tap: open (selecting: select). Hold: popup menu right away (selecting: select
                        // on release); hold and drag: move it (or the whole selection) onto a folder
                        val name = p.dir.name
                        val gesture = Modifier.longPressDrag(
                            key = name,
                            onLongPress = { if (!selecting) menuFor = name },
                            onRelease = { if (selecting) toggle(p) },
                            onDragStart = {
                                menuFor = null
                                val ids = if (name in selection) shown.filter { it.dir.name in selection }.map { it.dir.name } else listOf(name)
                                drag.start(ids, p.thumb)
                            },
                            onDrag = drag::moveTo,
                            onDrop = {
                                val t = drag.hover
                                val dirs = drag.ids.map { WorkFiles.projectDir(ctx, it) }
                                drag.end()
                                when {
                                    t == null -> {}
                                    t.newFolder -> folderInput = FolderInput(moveProjects = dirs)
                                    else -> moveProjects(dirs, t.folder)
                                }
                            },
                            onCancel = drag::end,
                        )
                        Box {
                            ProjectEntry(
                                p, columns,
                                folderLabel = p.meta.folder.takeIf { viewAll },
                                byChange = sort == ProjectSort.CHANGED,
                                tileBg = tileBg,
                                selected = name in selection, selecting = selecting,
                                dragged = drag.active && name in drag.ids,
                                gesture = gesture,
                                onOpen = { if (selecting) toggle(p) else onOpenProject(name) },
                                onMenu = { menuFor = name },
                            )
                            DropdownMenu(expanded = menuFor == p.dir.name, onDismissRequest = { menuFor = null }) {
                                MenuItem(Icons.Filled.Brush, "Open") { menuFor = null; onOpenProject(p.dir.name) }
                                MenuItem(Icons.Filled.CheckCircle, "Select") { menuFor = null; selecting = true; selection = setOf(name) }
                                MenuItem(Icons.Filled.Edit, if (p.meta.title.isEmpty()) "Add title" else "Rename") { menuFor = null; renaming = p }
                                MenuItem(Icons.AutoMirrored.Filled.DriveFileMove, "Move to folder") { menuFor = null; moving = listOf(p) }
                                MenuItem(Icons.Filled.SaveAlt, "Save project file") {
                                    menuFor = null
                                    archiveFor = p
                                    archiveSaver.launch(ProjectStore.archiveName(p.meta.title, p.dir.name))
                                }
                                HorizontalDivider()
                                MenuItem(Icons.Filled.Delete, "Delete", MaterialTheme.colorScheme.error) { menuFor = null; confirmDelete = p }
                            }
                        }
                    }
                    if (folder != null && shown.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "This folder is empty. Drag projects onto the folder (long-press, then move) or use " +
                                    "Move to folder; gallery and video imports go into the open folder.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp),
                            )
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
            batchKind?.let { kind ->
                val scopes = remember(projects, folders, selection, sort) {
                    fun entries(list: List<ProjectItem>) =
                        list.sortedWith(sort.comparator).map { BatchEntry(it.dir, it.meta.title, it.manifest.createdAt) }
                    buildList {
                        if (selection.isNotEmpty()) add(BatchScope("sel", "Selected", entries(projects.filter { it.dir.name in selection })))
                        add(BatchScope("all", "All projects", entries(projects)))
                        add(BatchScope("top", "Not in a folder", entries(projects.filter { it.meta.folder == null })))
                        folders.forEach { f -> add(BatchScope("f:$f", f, entries(projects.filter { it.meta.folder == f }))) }
                    }.filter { it.key == "all" || it.entries.isNotEmpty() } // (nothing to export: not offered)
                }
                BatchExportDialog(
                    kind, scopes, batchInitial, appSettings, appPrefs, treeLabel,
                    onPickTree = { treePicker.launch(exportTree) },
                    onCancel = { batchKind = null },
                    onStart = { startBatch(kind, it) },
                )
            }
            batch?.let { b ->
                BatchProgressDialog(
                    b,
                    onCancel = { batch = b.copy(cancelled = true); batchJob?.cancel() },
                    onClose = { batch = null; batchJob = null },
                )
            }
            // while dragging: every place to drop on, also folders scrolled out of view
            if (drag.active) {
                val from = projects.filter { it.dir.name in drag.ids }.map { it.meta.folder }.toSet()
                DropBar(
                    drag,
                    targets = buildList {
                        if (from.any { it != null }) add(DropTarget(null))
                        folders.filter { f -> from != setOf(f) }.forEach { add(DropTarget(it)) }
                        add(DropTarget(null, newFolder = true))
                    },
                    count = drag.ids.size,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                DragPreview(drag, rootOrigin)
            }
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
                                folder?.let { f -> ProjectStore.setFolder(WorkFiles.projectDir(ctx, it.projectId), f) }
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

    if (helpOpen) HelpDialog { helpOpen = false }

    renaming?.let { p ->
        TextInputDialog(
            "Project title", p.meta.title, "Title (empty = date)", "Save",
            onDismiss = { renaming = null }, allowEmpty = true,
        ) { t ->
            ProjectStore.setTitle(p.dir, t)
            renaming = null
            reload++
        }
    }
    moving?.let { list ->
        val dirs = list.map { it.dir }
        MoveToFolderDialog(
            folders, list.map { it.meta.folder }.distinct().singleOrNull(),
            count = list.size,
            onDismiss = { moving = null },
            onNewFolder = { moving = null; folderInput = FolderInput(moveProjects = dirs) },
        ) { f ->
            moving = null
            moveProjects(dirs, f)
        }
    }
    confirmDeleteMany?.let { list ->
        var typed by remember { mutableStateOf("") }
        val bytes = list.sumOf { it.size }
        AlertDialog(
            onDismissRequest = { confirmDeleteMany = null },
            title = { Text("Delete ${list.size} projects?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "All shots, edits and backups of these projects will be removed " +
                            "(${Formatter.formatShortFileSize(ctx, bytes)}). This cannot be undone.",
                    )
                    Text("Type $MASS_DELETE_PHRASE to confirm:", fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        typed, { typed = it }, singleLine = true, placeholder = { Text(MASS_DELETE_PHRASE) },
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        list.forEach { it.dir.deleteRecursively() }
                        confirmDeleteMany = null
                        endSelect()
                        reload++
                    },
                    enabled = typed.trim() == MASS_DELETE_PHRASE,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete ${list.size}") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteMany = null }) { Text("Cancel") } },
        )
    }
    folderInput?.let { fi ->
        val old = fi.rename
        TextInputDialog(
            if (old != null) "Rename folder" else "New folder", old ?: "", "Folder name",
            if (old != null) "Rename" else "Create",
            onDismiss = { folderInput = null },
            validate = { n -> if (n != old && folders.any { it.equals(n, ignoreCase = true) }) "A folder with this name exists" else null },
        ) { n ->
            if (old != null) {
                if (n != old && ProjectStore.renameFolder(ctx, old, n) && folder == old) folder = n
            } else {
                ProjectStore.createFolder(ctx, n)
                if (fi.moveProjects.isNotEmpty()) moveProjects(fi.moveProjects, n)
            }
            folderInput = null
            reload++
        }
    }
    styling?.let { f ->
        FolderStyleDialog(
            name = f,
            color = folderLooks[f]?.color,
            icon = folderLooks[f]?.icon,
            onDismiss = { styling = null },
            onPickIcon = {
                iconFor = f
                iconPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onAdjustIcon = {
                scope.launch {
                    // the stored original picture (icons from before: the icon itself)
                    val edit = withContext(Dispatchers.IO) {
                        runCatching {
                            val info = ProjectStore.folderInfos(ctx).first { it.name == f }
                            val src = ProjectStore.folderIconSource(ctx, info)
                            val file = src ?: ProjectStore.folderIconFile(ctx, info) ?: error("No picture")
                            IconEdit(f, BitmapIO.decode(file, 1600), info.iconFrame.takeIf { src != null }, newSource = src == null)
                        }
                    }
                    edit.onSuccess { iconEdit = it }
                        .onFailure { Toast.makeText(ctx, "Could not open the picture: ${it.message}", Toast.LENGTH_LONG).show() }
                }
            },
            onRemoveIcon = {
                scope.launch {
                    withContext(Dispatchers.IO) { ProjectStore.removeFolderIcon(ctx, f) }
                    reload++
                }
            },
            onColor = { c ->
                ProjectStore.setFolderColor(ctx, f, c?.toArgb())
                reload++
            },
        )
    }
    confirmDeleteFolder?.let { f ->
        AlertDialog(
            onDismissRequest = { confirmDeleteFolder = null },
            title = { Text("Remove folder “$f”?") },
            text = { Text("Its projects are not deleted: they move back to Projects.") },
            confirmButton = {
                TextButton(onClick = {
                    ProjectStore.deleteFolder(ctx, f)
                    confirmDeleteFolder = null
                    reload++
                }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteFolder = null }) { Text("Cancel") } },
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
            title = { Text(if (p.meta.title.isEmpty()) "Delete project?" else "Delete “${p.meta.title}”?") },
            text = { Text("All shots, edits and backups of this project will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    p.dir.deleteRecursively()
                    confirmDelete = null
                    selection = selection - p.dir.name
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
            HelpMode(
                "Project file",
                "The box button at the top right opens a project saved with \"Save project file\" (long-press " +
                    "a project): all shots, edits and the selection come back, e.g. on another phone.",
                pros = listOf("Nothing is lost", "Good as a backup"),
                cons = listOf("Only files saved by this app"),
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

@Composable
private fun MenuItem(icon: ImageVector, text: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = color) },
        leadingIcon = { Icon(icon, null, tint = if (color == Color.Unspecified) LocalContentColor.current else color) },
        onClick = onClick,
    )
}

/** A project as a grid tile ([columns] > 1) or a list row; long-press (or ⋮) opens its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectEntry(
    p: ProjectItem,
    columns: Int,
    /** The project's folder, shown in the "all" view. */
    folderLabel: String?,
    /** Sorted by last change: that date is shown instead of the creation date. */
    byChange: Boolean,
    /** Draws the background behind the picture (setting). */
    tileBg: Modifier,
    selected: Boolean,
    selecting: Boolean,
    /** Being dragged: shown faded. */
    dragged: Boolean,
    /** Long-press / drag handling ([longPressDrag]), placed after the click handling. */
    gesture: Modifier,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
) {
    val ctx = LocalContext.current
    val shownTime = if (byChange) p.changed else p.manifest.createdAt
    val date = remember(shownTime, byChange) {
        val d = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(shownTime))
        if (byChange) "changed $d" else d
    }
    val primary = MaterialTheme.colorScheme.primary
    val fade = Modifier.alpha(if (dragged) 0.35f else 1f)
    if (columns > 1) {
        Box(
            fade.aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else tileBg)
                .then(if (selected) Modifier.border(3.dp, primary, RoundedCornerShape(10.dp)) else Modifier)
                .clickable(onClick = onOpen)
                .then(gesture),
            contentAlignment = Alignment.Center,
        ) {
            p.thumb?.let {
                Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(if (selected) 8.dp else 4.dp))
            }
            if (p.meta.title.isNotEmpty() && columns <= 4) {
                Text(
                    p.meta.title, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            if (selecting) SelectMark(selected, Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
    } else {
        Card(
            fade.fillMaxWidth().clip(CardDefaults.shape)
                .then(if (selected) Modifier.border(2.dp, primary, CardDefaults.shape) else Modifier)
                .clickable(onClick = onOpen)
                .then(gesture),
            colors = if (selected) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
        ) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                p.thumb?.let {
                    Image(
                        it.asImageBitmap(), null, contentScale = ContentScale.Fit,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).then(tileBg).padding(2.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    val titled = p.meta.title.isNotEmpty()
                    Text(
                        if (titled) p.meta.title else date, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (titled) FontWeight.Medium else null,
                    )
                    Text(
                        listOfNotNull(
                            folderLabel?.let { "📁 $it" },
                            date.takeIf { titled },
                            (p.manifest.frames.size + 1).let { if (it == 1) "1 shot" else "$it shots" },
                            Formatter.formatShortFileSize(ctx, p.size),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selecting) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { SelectMark(selected) }
                else IconButton(onClick = onMenu) { Icon(Icons.Filled.MoreVert, "More") }
            }
        }
    }
}

@Composable
private fun SelectMark(selected: Boolean, modifier: Modifier = Modifier) {
    Icon(
        if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
        if (selected) "Selected" else "Not selected",
        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        modifier = modifier.size(22.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
    )
}

/** Bar of drop targets shown at the top while projects are dragged. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DropBar(drag: DragState, targets: List<DropTarget>, count: Int, modifier: Modifier) {
    Surface(
        modifier.fillMaxWidth().padding(8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 10.dp,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (count == 1) "Drop on a folder to move the project" else "Drop on a folder to move $count projects",
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                targets.forEach { t ->
                    val hovered = drag.hover == t
                    val slot = when {
                        t.newFolder -> "bar:+new"
                        t.folder == null -> "bar:root"
                        else -> "bar:${t.folder}"
                    }
                    Surface(
                        Modifier.dropTarget(drag, slot, t),
                        shape = RoundedCornerShape(10.dp),
                        color = if (hovered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (hovered) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                when {
                                    t.newFolder -> Icons.Filled.CreateNewFolder
                                    t.folder == null -> Icons.Filled.Home
                                    else -> Icons.Filled.Folder
                                },
                                null, Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    t.newFolder -> "New folder"
                                    t.folder == null -> "Projects"
                                    else -> t.folder
                                },
                                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The dragged project's thumbnail under the finger (with the number of projects moved). */
@Composable
private fun DragPreview(drag: DragState, rootOrigin: Offset) {
    val half = with(LocalDensity.current) { 36.dp.toPx() }
    Box(
        Modifier
            .offset { IntOffset((drag.pointer.x - rootOrigin.x - half).roundToInt(), (drag.pointer.y - rootOrigin.y - half * 2.2f).roundToInt()) }
            .size(72.dp),
    ) {
        Surface(shape = RoundedCornerShape(12.dp), shadowElevation = 12.dp, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxSize()) {
            drag.thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp)) }
        }
        if (drag.ids.size > 1) {
            Text(
                "${drag.ids.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
internal fun FolderGlyph(look: FolderLook?, size: Dp, tint: Color) = FolderGlyph(look, tint, Modifier.size(size))

/**
 * The folder symbol in [tint], square, filling [modifier]'s size; the folder's picture covers
 * the whole folder, cut to its shape (see-through parts show the folder color). [inside] is laid
 * out over the folder's body (e.g. the project count).
 */
@Composable
internal fun FolderGlyph(look: FolderLook?, tint: Color, modifier: Modifier, inside: @Composable BoxScope.() -> Unit = {}) {
    BoxWithConstraints(modifier.aspectRatio(1f)) {
        // Icons.Filled.Folder (24 units): the folder spans x 2..22, y 4..20; its body y 6..20
        val u = minOf(maxWidth, maxHeight) / 24f
        Icon(Icons.Filled.Folder, null, tint = tint, modifier = Modifier.fillMaxSize())
        look?.icon?.let {
            Image(
                it.asImageBitmap(), null, contentScale = ContentScale.Crop,
                modifier = Modifier.offset(x = u * FolderShape.LEFT, y = u * FolderShape.TOP)
                    .size(width = u * FolderShape.WIDTH, height = u * FolderShape.HEIGHT)
                    .clip(FolderShape),
            )
        }
        Box(
            Modifier.offset(x = u * 3.2f, y = u * 8f).size(width = u * 17.6f, height = u * 10.8f),
            contentAlignment = Alignment.Center,
            content = inside,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderEntry(
    name: String,
    count: Int,
    columns: Int,
    look: FolderLook?,
    hovered: Boolean,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
) {
    val glow = if (hovered) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier
    val c = look?.color
    // a set color tints the tile; otherwise the theme's folder color
    val container = when {
        hovered -> MaterialTheme.colorScheme.primaryContainer
        c != null -> c.copy(alpha = 0.28f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHigh)
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val onContainer = if (c != null && !hovered) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer
    val glyphTint = c ?: onContainer
    if (columns > 1) {
        // the folder symbol is the whole tile; its name sits in the strip below the folder body
        Box(
            Modifier.aspectRatio(1f).then(glow).clip(RoundedCornerShape(10.dp))
                .background(if (hovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
                .combinedClickable(onClick = onOpen, onLongClick = onMenu),
        ) {
            val folderColor = when {
                hovered -> MaterialTheme.colorScheme.primary
                c != null -> c
                else -> MaterialTheme.colorScheme.secondaryContainer
            }
            FolderGlyph(look, folderColor, Modifier.fillMaxSize()) {
                if (look?.icon == null && columns <= 4) {
                    Text(
                        "$count", fontSize = if (columns == 3) 15.sp else 12.sp, fontWeight = FontWeight.Medium,
                        color = if (c != null && !hovered) Color.Black.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Text(
                name, fontSize = if (columns >= 5) 9.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, lineHeight = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(4f / 24f)
                    .wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 4.dp),
            )
        }
    } else {
        Card(
            Modifier.fillMaxWidth()
                .then(if (hovered) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CardDefaults.shape) else Modifier)
                .clip(CardDefaults.shape).combinedClickable(onClick = onOpen, onLongClick = onMenu),
            colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                FolderGlyph(look, 60.dp, glyphTint)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(if (count == 1) "1 project" else "$count projects", style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = onMenu) { Icon(Icons.Filled.MoreVert, "More") }
            }
        }
    }
}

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
        // folded: only the "Scan New" button in the top bar ([ScanNewButton]) is left
    }
}

/** In the top bar while the "new sticker" panel is folded: opens it again. */
@Composable
private fun ScanNewButton(onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(start = 8.dp, end = 12.dp),
        modifier = Modifier.height(36.dp),
    ) {
        Icon(Icons.Filled.KeyboardArrowDown, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Scan New", fontSize = 13.sp, maxLines = 1)
    }
}

private val FOLDER_COLORS = listOf(
    Color(0xFFE57373), Color(0xFFFFB74D), Color(0xFFFFD54F), Color(0xFFAED581), Color(0xFF4DB6AC),
    Color(0xFF4FC3F7), Color(0xFF7986CB), Color(0xFFBA68C8), Color(0xFFF06292), Color(0xFFA1887F),
)

/** Folder look: a picture shown on the folder, and its color (null = default). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderStyleDialog(
    name: String,
    color: Color?,
    icon: Bitmap?,
    onDismiss: () -> Unit,
    onPickIcon: () -> Unit,
    onAdjustIcon: () -> Unit,
    onRemoveIcon: () -> Unit,
    onColor: (Color?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    FolderGlyph(FolderLook(color, icon), 150.dp, color ?: MaterialTheme.colorScheme.secondaryContainer)
                }
                Text("Icon", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onPickIcon) {
                        Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (icon == null) "Choose picture" else "Change")
                    }
                    if (icon != null) {
                        OutlinedButton(onClick = onAdjustIcon, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Adjust") }
                        TextButton(onClick = onRemoveIcon, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Remove") }
                    }
                }
                Text("Color", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // default (theme color)
                    Swatch(null, color == null) { onColor(null) }
                    FOLDER_COLORS.forEach { c -> Swatch(c, color?.toArgb() == c.toArgb()) { onColor(c) } }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun Swatch(c: Color?, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape)
            .background(c ?: MaterialTheme.colorScheme.secondaryContainer)
            .border(
                if (selected) 3.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                CircleShape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (c == null) Icon(Icons.Filled.FormatColorReset, "Default color", Modifier.size(18.dp))
        else if (selected) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = Color.Black.copy(alpha = 0.7f))
    }
}
