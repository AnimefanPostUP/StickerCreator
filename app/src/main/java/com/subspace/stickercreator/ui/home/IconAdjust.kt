package com.subspace.stickercreator.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntSize.Companion.Zero
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.subspace.stickercreator.data.FOLDER_ICON_ASPECT
import com.subspace.stickercreator.data.IconFrame
import com.subspace.stickercreator.data.ProjectStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full screen: place [source] in the icon box (the folder body's shape). Drag to move, pinch or
 * the slider to scale; it can be made smaller than the box (the rest stays transparent).
 * [folderColor] / [tint] are used for the live preview of the folder.
 */
@Composable
fun IconAdjustDialog(
    source: Bitmap,
    initial: IconFrame?,
    folderColor: Color,
    onCancel: () -> Unit,
    onSave: (IconFrame) -> Unit,
) {
    val image = remember(source) { source.asImageBitmap() }
    // fit = the whole picture inside the box; zoom is relative to "covers the box"
    val fitZoom = remember(source) {
        val cover = max(FOLDER_ICON_ASPECT / source.width, 1f / source.height)
        val fit = min(FOLDER_ICON_ASPECT / source.width, 1f / source.height)
        fit / cover
    }
    val minZoom = fitZoom * 0.25f
    val maxZoom = 8f
    var zoom by remember { mutableFloatStateOf(initial?.zoom ?: 1f) }
    var off by remember { mutableStateOf(Offset(initial?.x ?: 0f, initial?.y ?: 0f)) } // in box widths
    var area by remember { mutableStateOf(Zero) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(zoom, off) {
        delay(30)
        preview = withContext(Dispatchers.Default) { ProjectStore.renderIcon(source, IconFrame(zoom, off.x, off.y), 176, 108) }
    }

    fun box(a: IntSize): Rect {
        val w = min(a.width * 0.86f, a.height * 0.86f * FOLDER_ICON_ASPECT)
        val h = w / FOLDER_ICON_ASPECT
        return Rect(Offset((a.width - w) / 2f, (a.height - h) / 2f), Size(w, h))
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, "Cancel") }
                    Text("Adjust icon", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onSave(IconFrame(zoom, off.x, off.y)) }) { Text("Save", fontWeight = FontWeight.Bold) }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .onSizeChanged { area = it }
                        .pointerInput(source) {
                            detectTransformGestures { centroid, pan, gestureZoom, _ ->
                                val b = box(area)
                                val z = (zoom * gestureZoom).coerceIn(minZoom, maxZoom)
                                val k = z / zoom
                                // keep the point under the fingers in place while scaling
                                val c = centroid - b.center
                                val o = off * b.width
                                val n = (o - c) * k + c + pan
                                zoom = z
                                off = n / b.width
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val b = box(area)
                        val cover = max(b.width / source.width, b.height / source.height)
                        val d = cover * zoom
                        val w = source.width * d
                        val h = source.height * d
                        val tl = b.center + off * b.width - Offset(w / 2f, h / 2f)
                        // the frame: the folder's outline
                        val folder = FolderShape.path(b.size).apply { translate(b.topLeft) }
                        // see-through parts of the icon show the folder's color
                        drawPath(folder, folderColor)
                        val dst = IntOffset(tl.x.roundToInt(), tl.y.roundToInt())
                        val dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1))
                        // the part outside the folder faintly (to see what is cut off), the rest fully
                        drawImage(image, dstOffset = dst, dstSize = dstSize, alpha = 0.45f, filterQuality = FilterQuality.Medium)
                        clipPath(folder) {
                            drawImage(image, dstOffset = dst, dstSize = dstSize, filterQuality = FilterQuality.Medium)
                        }
                        // outside the folder: dimmed (still visible, to see what is cut off)
                        val outside = Path().apply {
                            fillType = PathFillType.EvenOdd
                            addRect(Rect(Offset.Zero, size))
                            addPath(folder)
                        }
                        drawPath(outside, Color.Black.copy(alpha = 0.45f))
                        drawPath(folder, Color.White, style = Stroke(2.dp.toPx()))
                    }
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FolderGlyph(FolderLook(folderColor, preview), 84.dp, folderColor)
                        Spacer(Modifier.width(16.dp))
                        Text(
                            "Drag to move, pinch or use the slider to scale. Smaller than the folder is fine: " +
                                "the folder color shows around it.",
                            fontSize = 12.sp, lineHeight = 15.sp,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ZoomOut, null, Modifier.size(20.dp))
                        Slider(
                            value = ln(zoom),
                            onValueChange = { zoom = exp(it) },
                            valueRange = ln(minZoom)..ln(maxZoom),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Icon(Icons.Filled.ZoomIn, null, Modifier.size(20.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { zoom = fitZoom; off = Offset.Zero }, modifier = Modifier.weight(1f)) { Text("Fit inside") }
                        OutlinedButton(onClick = { zoom = 1f; off = Offset.Zero }, modifier = Modifier.weight(1f)) { Text("Fill folder") }
                        FilledTonalButton(onClick = { off = Offset.Zero }, modifier = Modifier.weight(1f)) { Text("Center") }
                    }
                }
            }
        }
    }
}
