package com.subspace.stickercreator.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Custom icons (tinted like Material icons; lower alpha parts render lighter). */
object AppIcons {
    private fun icon(name: String, block: ImageVector.Builder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

    /** 2 × 2 checkerboard: transparency / preview background. */
    val Checker: ImageVector by lazy {
        icon("Checker") {
            fun sq(x: Float, y: Float, alpha: Float) = path(fill = SolidColor(Color.Black), fillAlpha = alpha) {
                moveTo(x, y); lineTo(x + 9f, y); lineTo(x + 9f, y + 9f); lineTo(x, y + 9f); close()
            }
            sq(3f, 3f, 1f); sq(12f, 12f, 1f)
            sq(12f, 3f, 0.3f); sq(3f, 12f, 0.3f)
        }
    }

    /** A deformed circle (sticker shape) with a lighter outer border around it. */
    val BorderBlob: ImageVector by lazy {
        // closed cubic blob: start point, then (c1, c2, end) triples
        val start = 12f to 6.5f
        val curves = listOf(
            floatArrayOf(15.5f, 6f, 18f, 8f, 17.5f, 11.5f),
            floatArrayOf(17f, 14.5f, 18f, 17f, 14.5f, 17.8f),
            floatArrayOf(11.5f, 18.5f, 9.5f, 17f, 7.5f, 16f),
            floatArrayOf(5.5f, 14.5f, 6f, 11.5f, 7f, 9.5f),
            floatArrayOf(8f, 7.5f, 9.5f, 6.8f, 12f, 6.5f),
        )
        fun PathBuilder.blob(scale: Float) {
            fun x(v: Float) = 12f + (v - 12f) * scale
            fun y(v: Float) = 12.2f + (v - 12.2f) * scale
            moveTo(x(start.first), y(start.second))
            for (c in curves) curveTo(x(c[0]), y(c[1]), x(c[2]), y(c[3]), x(c[4]), y(c[5]))
            close()
        }
        icon("BorderBlob") {
            path(fill = SolidColor(Color.Black), fillAlpha = 0.38f) { blob(1.62f) }
            path(fill = SolidColor(Color.Black)) { blob(1f) }
        }
    }
}
