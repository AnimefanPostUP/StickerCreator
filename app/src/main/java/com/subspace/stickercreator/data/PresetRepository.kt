package com.subspace.stickercreator.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Preset(val name: String, val settings: EditSettings, val builtIn: Boolean = false) {
    /** Unique over built-in and custom presets (they may share a name). */
    val id: String get() = (if (builtIn) "b:" else "c:") + name
}

/**
 * Presets are stored as one JSON file in app storage, their display order (per built-in / custom
 * tab) in another. [presets] lists built-ins first, each group in its saved order.
 */
class PresetRepository(context: Context) {
    private val file = File(context.filesDir, "presets.json")
    private val orderFile = File(context.filesDir, "preset_order.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    private var order: List<String> = loadOrder()
    private val _presets = MutableStateFlow(sorted(BUILT_IN + loadUser()))
    val presets: StateFlow<List<Preset>> = _presets.asStateFlow()

    private fun loadUser(): List<Preset> = runCatching {
        if (file.exists()) json.decodeFromString<List<Preset>>(file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    private fun loadOrder(): List<String> = runCatching {
        if (orderFile.exists()) json.decodeFromString<List<String>>(orderFile.readText()) else emptyList()
    }.getOrDefault(emptyList())

    /** Built-ins first; within each group by the saved order, unknown (new) ones at the end. */
    private fun sorted(all: List<Preset>): List<Preset> {
        val idx = order.withIndex().associate { it.value to it.index }
        return all.withIndex().sortedWith(
            compareBy<IndexedValue<Preset>> { if (it.value.builtIn) 0 else 1 }
                .thenBy { idx[it.value.id] ?: (Int.MAX_VALUE / 2 + it.index) },
        ).map { it.value }
    }

    fun find(id: String): Preset? = _presets.value.firstOrNull { it.id == id }

    @Synchronized
    fun save(name: String, settings: EditSettings) {
        val user = loadUser().filterNot { it.name == name } + Preset(name, settings)
        write(user)
    }

    @Synchronized
    fun delete(name: String) = write(loadUser().filterNot { it.name == name })

    /** Moves [p] by [delta] places within its own group (built-in or custom). */
    @Synchronized
    fun move(p: Preset, delta: Int) {
        val group = _presets.value.filter { it.builtIn == p.builtIn }.map { it.id }.toMutableList()
        val i = group.indexOf(p.id)
        val j = (i + delta).coerceIn(0, group.size - 1)
        if (i < 0 || i == j) return
        group.removeAt(i)
        group.add(j, p.id)
        val other = _presets.value.filter { it.builtIn != p.builtIn }.map { it.id }
        order = if (p.builtIn) group + other else other + group
        runCatching {
            val tmp = File(orderFile.parentFile, orderFile.name + ".tmp")
            tmp.writeText(json.encodeToString(order))
            tmp.renameTo(orderFile)
        }
        _presets.value = sorted(_presets.value)
    }

    private fun write(user: List<Preset>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(user))
        tmp.renameTo(file)
        _presets.value = sorted(BUILT_IN + user)
    }

    companion object {
        val BUILT_IN = listOf(
            Preset("Marker colors", EditSettings(mode = RenderMode.COLOR, saturation = 0.15f, contrast = 0.1f), true),
            Preset("Punchy sticker", EditSettings(mode = RenderMode.HIGH_CONTRAST, saturation = 0.3f, contrast = 0.15f, borderWidth = 0.35f), true),
            Preset("Smooth line art", EditSettings(mode = RenderMode.LINE_ART, inkThreshold = 0.5f, inkSoftness = 0.06f, lineSmoothing = 0.5f, borderWidth = 0.3f), true),
            Preset("Ink only (transparent)", EditSettings(mode = RenderMode.LINE_ART, lineArtTransparentPaper = true, borderWidth = 0f), true),
        )
    }
}
