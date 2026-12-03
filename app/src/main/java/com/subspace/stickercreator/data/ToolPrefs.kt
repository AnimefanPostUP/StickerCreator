package com.subspace.stickercreator.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** One tool set's configuration (selection tools, or the ink paint tools). */
@Serializable
data class ToolSnapshot(
    val tool: SelectTool = SelectTool.LASSO,
    val mode: SelectMode = SelectMode.ADD,
    val brush: BrushKind = BrushKind.PAINT,
    val radius: Float = 0.015f,
    val smart: Boolean = true,
    /** Refine brush: optimized for lines. */
    val refineLines: Boolean = false,
    /** Remembered sensitivity ("is it paper?" tolerance) per tool key ([SelectionOp.toolKey]). */
    val tolerance: Map<String, Float> = emptyMap(),
    /** Remembered outline gap closing per tool key. */
    val gap: Map<String, Float> = emptyMap(),
    /** Outline cleanup: also the edges of holes inside the selection. */
    val cleanupInner: Boolean = false,
)

/**
 * Tool settings of one project (not part of the undo history): which tool is selected, brush
 * sizes and each tool's sensitivity, so they are still there when the project is reopened.
 */
@Serializable
data class ToolPrefs(
    val select: ToolSnapshot = ToolSnapshot(),
    val ink: ToolSnapshot = ToolSnapshot(tool = SelectTool.BRUSH, radius = 0.03f),
    val inkMode: InkMode = InkMode.STRONGER,
    val inkStrength: Float = 0.5f,
    val inkSoftness: Float = 0.6f,
    val inkShow: Boolean = true,
    /** Brush size in the outline cleanup review. */
    val cleanupRadius: Float = 0.02f,
    /** Retouch tab: tool, brush size, strength, softness, paint color, smart repair. */
    val retouchTool: RetouchTool = RetouchTool.REPAIR,
    val retouchRadius: Float = 0.02f,
    val retouchStrength: Float = 0.6f,
    val retouchSoftness: Float = 0.4f,
    val retouchColor: Int = -1,
    val retouchSmart: Boolean = true,
    /** Edge fix brush: stronger / weaker / reset. */
    val edgeMode: InkMode = InkMode.STRONGER,
) {
    companion object {
        private const val FILE = "tools.json"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun load(projectDir: File): ToolPrefs = runCatching {
            val f = File(projectDir, FILE)
            if (f.exists()) json.decodeFromString<ToolPrefs>(f.readText()) else ToolPrefs()
        }.getOrDefault(ToolPrefs())

        @Synchronized
        fun save(projectDir: File, prefs: ToolPrefs) {
            runCatching {
                val tmp = File(projectDir, "$FILE.tmp")
                tmp.writeText(json.encodeToString(prefs))
                tmp.renameTo(File(projectDir, FILE))
            }
        }
    }
}
