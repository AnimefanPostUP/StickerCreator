package com.subspace.stickercreator.ui.capture

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.ui.common.CropPane
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Crop / rotate a freshly created project's reference, then continue ([onDone]). */
@Composable
fun CropScreen(projectId: String, onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    val dir = remember(projectId) { File(WorkFiles.projectsDir(ctx), projectId) }
    LaunchedEffect(projectId) {
        bitmap = withContext(Dispatchers.Default) {
            Project.open(dir)?.use { it.referenceBitmap() }
        }
        if (bitmap == null) onDone(projectId)
    }
    val bmp = bitmap
    if (bmp == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    CropPane(
        bitmap = bmp,
        busy = busy,
        onSkip = { onDone(projectId) },
        onApply = { turns, r ->
            busy = true
            scope.launch {
                withContext(Dispatchers.Default) {
                    Project.open(dir)?.use { it.reframeReference(turns, r.l, r.t, r.r, r.b) }
                }
                busy = false
                onDone(projectId)
            }
        },
    )
}
