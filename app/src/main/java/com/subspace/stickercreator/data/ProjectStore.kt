package com.subspace.stickercreator.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.subspace.stickercreator.image.BitmapIO
import android.net.Uri
import com.subspace.stickercreator.scan.Project
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** User-facing project info, kept in its own file so the scan / editor code never overwrites it. */
@Serializable
data class ProjectMeta(
    val title: String = "",
    /** Folder name, null = top level. */
    val folder: String? = null,
)

/**
 * A folder: its name, color ([color] ARGB, null = default) and picture: [icon] is the finished
 * icon, [iconSource] the picture it was cut from with [iconFrame] (to adjust it again).
 */
@Serializable
data class FolderInfo(
    val name: String,
    val color: Int? = null,
    val icon: String? = null,
    val iconSource: String? = null,
    val iconFrame: IconFrame? = null,
)

/**
 * How a picture sits in the icon box (aspect [FOLDER_ICON_ASPECT]): [zoom] 1 = it just covers
 * the box (below 1 it gets smaller than the box, the rest stays transparent); [x], [y] = its
 * center's offset from the box's center, in box widths.
 */
@Serializable
data class IconFrame(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

/** Width / height of a folder icon: the folder symbol it fills (and is cut to the shape of). */
const val FOLDER_ICON_ASPECT = 20f / 16f

/**
 * Titles, folders and project files (.zip archives of a project's folder).
 * Folders are only names: a project belongs to the folder named in its [ProjectMeta]; the list
 * of folders is kept separately so empty folders exist too.
 */
object ProjectStore {
    private const val META = "meta.json"
    private const val FOLDERS = "folders.json"
    private const val MANIFEST = "manifest.json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ---------------- meta ----------------

    fun meta(dir: File): ProjectMeta = runCatching {
        json.decodeFromString<ProjectMeta>(File(dir, META).readText())
    }.getOrDefault(ProjectMeta())

    fun saveMeta(dir: File, meta: ProjectMeta) {
        val tmp = File(dir, "$META.tmp")
        tmp.writeText(json.encodeToString(meta))
        tmp.renameTo(File(dir, META))
    }

    fun setTitle(dir: File, title: String) = saveMeta(dir, meta(dir).copy(title = title.trim()))

    fun setFolder(dir: File, folder: String?) = saveMeta(dir, meta(dir).copy(folder = folder))

    /** Bytes used by everything in the project's folder. */
    fun size(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * When the project's content last changed (edits, shots): the newest file, leaving out what
     * changes without editing (its list picture, title / folder, tool settings). 0 = unknown.
     */
    fun lastChange(dir: File): Long = dir.walkTopDown()
        .filter { it.isFile && it.name !in NOT_CONTENT && !it.name.endsWith(".tmp") }
        .maxOfOrNull { it.lastModified() } ?: 0L

    private val NOT_CONTENT = setOf("icon.png", META, "tools.json")

    // ---------------- folders ----------------

    /** All folders with their look ([FolderInfo.color], [FolderInfo.icon]). */
    fun folderInfos(ctx: Context): List<FolderInfo> {
        val text = runCatching { File(WorkFiles.projectsDir(ctx), FOLDERS).readText() }.getOrNull() ?: return emptyList()
        return runCatching { json.decodeFromString<List<FolderInfo>>(text) }
            // (first version: only the names)
            .recoverCatching { json.decodeFromString<List<String>>(text).map { FolderInfo(it) } }
            .getOrDefault(emptyList())
    }

    fun folders(ctx: Context): List<String> = folderInfos(ctx).map { it.name }

    private fun saveFolders(ctx: Context, list: List<FolderInfo>) {
        val f = File(WorkFiles.projectsDir(ctx), FOLDERS)
        val tmp = File(f.parentFile, "$FOLDERS.tmp")
        tmp.writeText(json.encodeToString(list.distinctBy { it.name }.sortedBy { it.name.lowercase() }))
        tmp.renameTo(f)
    }

    /** Changes folder [name] (added first if it is only known from a project). */
    private fun updateFolder(ctx: Context, name: String, change: (FolderInfo) -> FolderInfo) {
        val list = folderInfos(ctx)
        saveFolders(ctx, if (list.any { it.name == name }) list.map { if (it.name == name) change(it) else it } else list + change(FolderInfo(name)))
    }

    /** False if the name is blank or taken. */
    fun createFolder(ctx: Context, name: String): Boolean {
        val n = name.trim()
        val list = folderInfos(ctx)
        if (n.isEmpty() || list.any { it.name.equals(n, ignoreCase = true) }) return false
        saveFolders(ctx, list + FolderInfo(n))
        return true
    }

    fun renameFolder(ctx: Context, old: String, new: String): Boolean {
        val n = new.trim()
        val list = folderInfos(ctx)
        if (n.isEmpty() || (n != old && list.any { it.name.equals(n, ignoreCase = true) && it.name != old })) return false
        updateFolder(ctx, old) { it.copy(name = n) }
        forEachProject(ctx) { d, m -> if (m.folder == old) saveMeta(d, m.copy(folder = n)) }
        return true
    }

    /** Removes the folder; its projects move to the top level (nothing is deleted). */
    fun deleteFolder(ctx: Context, name: String) {
        val list = folderInfos(ctx)
        list.find { it.name == name }?.let { deleteIconFiles(ctx, it) }
        saveFolders(ctx, list.filter { it.name != name })
        forEachProject(ctx) { d, m -> if (m.folder == name) saveMeta(d, m.copy(folder = null)) }
    }

    /** [argb] null = the default color. */
    fun setFolderColor(ctx: Context, name: String, argb: Int?) = updateFolder(ctx, name) { it.copy(color = argb) }

    private fun iconsDir(ctx: Context) = File(WorkFiles.projectsDir(ctx), ".folder_icons").apply { mkdirs() }

    fun folderIconFile(ctx: Context, info: FolderInfo): File? = info.icon?.let { File(iconsDir(ctx), it) }?.takeIf { it.exists() }

    /** The picture the folder's icon was cut from, or null (none / icon from an older version). */
    fun folderIconSource(ctx: Context, info: FolderInfo): File? =
        info.iconSource?.let { File(iconsDir(ctx), it) }?.takeIf { it.exists() }

    /** Loads a picture (e.g. from the gallery) to cut an icon from. */
    fun loadIconSource(ctx: Context, uri: Uri): Bitmap {
        val tmp = WorkFiles.importUri(ctx, uri)
        try {
            return BitmapIO.decode(tmp, ICON_SOURCE_MAX)
        } finally {
            tmp.delete()
        }
    }

    /**
     * Cuts the folder's icon from [source] as placed by [frame] and stores it. [newSource]: the
     * picture is new and is stored too (otherwise the stored one is kept).
     */
    fun setFolderIcon(ctx: Context, name: String, source: Bitmap, frame: IconFrame, newSource: Boolean) {
        val old = folderInfos(ctx).find { it.name == name }
        old?.let { folderIconFile(ctx, it)?.delete() }
        val stamp = System.currentTimeMillis()
        val iconName = "icon_$stamp.png"
        BitmapIO.savePng(renderIcon(source, frame, ICON_W, ICON_H), File(iconsDir(ctx), iconName))
        var srcName = old?.iconSource
        if (newSource || srcName == null) {
            old?.let { folderIconSource(ctx, it)?.delete() }
            srcName = "src_$stamp.png"
            BitmapIO.savePng(source, File(iconsDir(ctx), srcName))
        }
        updateFolder(ctx, name) { it.copy(icon = iconName, iconSource = srcName, iconFrame = frame) }
    }

    fun removeFolderIcon(ctx: Context, name: String) {
        folderInfos(ctx).find { it.name == name }?.let { deleteIconFiles(ctx, it) }
        updateFolder(ctx, name) { it.copy(icon = null, iconSource = null, iconFrame = null) }
    }

    private fun deleteIconFiles(ctx: Context, info: FolderInfo) {
        folderIconFile(ctx, info)?.delete()
        folderIconSource(ctx, info)?.delete()
    }

    /** [source] placed by [frame] into a transparent [w] x [h] image. */
    fun renderIcon(source: Bitmap, frame: IconFrame, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cover = maxOf(w.toFloat() / source.width, h.toFloat() / source.height)
        val d = cover * frame.zoom
        val m = Matrix().apply {
            postScale(d, d)
            postTranslate(w / 2f + frame.x * w - source.width * d / 2f, h / 2f + frame.y * w - source.height * d / 2f)
        }
        Canvas(out).drawBitmap(source, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    private const val ICON_W = 440
    private val ICON_H = (ICON_W / FOLDER_ICON_ASPECT).toInt()
    private const val ICON_SOURCE_MAX = 1600

    private fun forEachProject(ctx: Context, f: (File, ProjectMeta) -> Unit) {
        WorkFiles.projectsDir(ctx).listFiles { d -> d.isDirectory && !d.name.startsWith(".") }.orEmpty().forEach { f(it, meta(it)) }
    }

    // ---------------- project files ----------------

    /** Writes the whole project (shots, edits, selection) as a zip to [uri]. */
    fun exportArchive(ctx: Context, dir: File, uri: Uri) {
        val out = requireNotNull(ctx.contentResolver.openOutputStream(uri)) { "Cannot write the file" }
        ZipOutputStream(out.buffered()).use { zip ->
            dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(dir).invariantSeparatorsPath))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Unpacks a project file from [uri] as a new project (in [folder]) and returns its id.
     * Throws if it is not a Sticker Creator project.
     */
    fun importArchive(ctx: Context, uri: Uri, folder: String?): String {
        val root = WorkFiles.projectsDir(ctx)
        // (several files imported in a row: never the same id twice)
        var stamp = System.currentTimeMillis()
        while (File(root, "p_$stamp").exists() || File(root, ".import_p_$stamp").exists()) stamp++
        val id = "p_$stamp"
        val tmp = File(root, ".import_$id").apply { deleteRecursively(); mkdirs() }
        try {
            val input = requireNotNull(ctx.contentResolver.openInputStream(uri)) { "Cannot open the file" }
            ZipInputStream(input.buffered()).use { zip ->
                val base = tmp.canonicalPath + File.separator
                while (true) {
                    val e = zip.nextEntry ?: break
                    val target = File(tmp, e.name)
                    // no paths leading outside the project folder
                    require(target.canonicalPath.startsWith(base)) { "Invalid entry ${e.name}" }
                    if (e.isDirectory) target.mkdirs()
                    else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            require(File(tmp, MANIFEST).exists() && Project.readManifest(tmp) != null) {
                "This is not a Sticker Creator project file"
            }
            Project.assignId(tmp, id)
            if (folder != null) setFolder(tmp, folder)
            val dir = File(root, id)
            check(tmp.renameTo(dir)) { "Could not store the project" }
            meta(dir).folder?.let { if (it !in folders(ctx)) createFolder(ctx, it) }
            return id
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** A file name for the project's archive. */
    fun archiveName(title: String, id: String): String {
        val clean = title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().replace(' ', '_')
        return "${clean.ifEmpty { id }}.stickerproject.zip"
    }
}
