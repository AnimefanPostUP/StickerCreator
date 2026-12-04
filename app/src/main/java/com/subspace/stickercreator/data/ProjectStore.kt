package com.subspace.stickercreator.data

import android.content.Context
import android.graphics.Bitmap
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

/** A folder: its name, color ([color] ARGB, null = default) and picture ([icon] file name). */
@Serializable
data class FolderInfo(val name: String, val color: Int? = null, val icon: String? = null)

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
        list.find { it.name == name }?.let { folderIconFile(ctx, it)?.delete() }
        saveFolders(ctx, list.filter { it.name != name })
        forEachProject(ctx) { d, m -> if (m.folder == name) saveMeta(d, m.copy(folder = null)) }
    }

    /** [argb] null = the default color. */
    fun setFolderColor(ctx: Context, name: String, argb: Int?) = updateFolder(ctx, name) { it.copy(color = argb) }

    private fun iconsDir(ctx: Context) = File(WorkFiles.projectsDir(ctx), ".folder_icons").apply { mkdirs() }

    fun folderIconFile(ctx: Context, info: FolderInfo): File? = info.icon?.let { File(iconsDir(ctx), it) }?.takeIf { it.exists() }

    /** Uses the picture at [uri] (square crop, small) as the folder's icon; null removes it. */
    fun setFolderIcon(ctx: Context, name: String, uri: Uri?) {
        val old = folderInfos(ctx).find { it.name == name }
        old?.let { folderIconFile(ctx, it)?.delete() }
        if (uri == null) { updateFolder(ctx, name) { it.copy(icon = null) }; return }
        val tmp = WorkFiles.importUri(ctx, uri)
        try {
            val bmp = BitmapIO.decode(tmp, ICON_SIZE * 2)
            val side = minOf(bmp.width, bmp.height)
            val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            val icon = Bitmap.createScaledBitmap(square, ICON_SIZE, ICON_SIZE, true)
            val file = "icon_${System.currentTimeMillis()}.png"
            BitmapIO.savePng(icon, File(iconsDir(ctx), file))
            updateFolder(ctx, name) { it.copy(icon = file) }
        } finally {
            tmp.delete()
        }
    }

    private const val ICON_SIZE = 256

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
        val id = "p_${System.currentTimeMillis()}"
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
