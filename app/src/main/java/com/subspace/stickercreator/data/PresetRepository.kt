package com.subspace.stickercreator.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Preset(val name: String, val settings: EditSettings, val builtIn: Boolean = false)

/** Presets are stored as one JSON file in app storage. Built-ins are always listed first. */
class PresetRepository(context: Context) {
    private val file = File(context.filesDir, "presets.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    private val _presets = MutableStateFlow(BUILT_IN + loadUser())
    val presets: StateFlow<List<Preset>> = _presets.asStateFlow()

    private fun loadUser(): List<Preset> = runCatching {
        if (file.exists()) json.decodeFromString<List<Preset>>(file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(name: String, settings: EditSettings) {
        val user = loadUser().filterNot { it.name == name } + Preset(name, settings)
        write(user)
    }

    @Synchronized
    fun delete(name: String) = write(loadUser().filterNot { it.name == name })

    private fun write(user: List<Preset>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(user))
        tmp.renameTo(file)
        _presets.value = BUILT_IN + user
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
