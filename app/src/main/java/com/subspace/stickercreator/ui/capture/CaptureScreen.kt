package com.subspace.stickercreator.ui.capture

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.ui.common.CameraPane
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single photo -> new project (lens + angle corrected) -> editor.
 * More shots can be added from the editor later ("Add shots").
 */
@Composable
fun CaptureScreen(onCreated: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    CameraPane(
        title = "Photo",
        hint = "Fit the whole drawing in the frame. Hold the phone flat above it for the best angle correction.",
        busy = busy,
        allowAutoShoot = false,
        onCancel = onBack,
        onShot = { shot ->
            busy = true
            scope.launch {
                val id = withContext(Dispatchers.Default) {
                    Project.create(WorkFiles.projectsDir(ctx)).use { p ->
                        p.setReferenceFromCamera(shot.raw, shot.rotation, shot.motion, shot.lens)
                        shot.raw.recycle()
                        p.manifest.id
                    }
                }
                busy = false
                onCreated(id)
            }
        },
    )
}
