package com.subspace.stickercreator.data

import android.content.Context
import android.net.Uri
import java.io.File

/** Images handed between screens live in filesDir/work and are referred to by file name. */
object WorkFiles {
    fun workDir(ctx: Context) = File(ctx.filesDir, "work").apply { mkdirs() }
    fun projectsDir(ctx: Context) = File(ctx.filesDir, "projects").apply { mkdirs() }
    fun projectDir(ctx: Context, id: String) = File(projectsDir(ctx), id)

    fun newWorkFile(ctx: Context, prefix: String = "img", ext: String = "jpg") =
        File(workDir(ctx), "${prefix}_${System.currentTimeMillis()}.$ext")

    fun workFile(ctx: Context, name: String) = File(workDir(ctx), name)

    fun importUri(ctx: Context, uri: Uri): File {
        val out = newWorkFile(ctx, "import")
        ctx.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open $uri" }
            out.outputStream().use { input.copyTo(it) }
        }
        return out
    }
}
