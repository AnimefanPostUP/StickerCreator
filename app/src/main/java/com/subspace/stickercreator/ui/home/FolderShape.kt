package com.subspace.stickercreator.ui.home

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * The silhouette of Icons.Filled.Folder (tab + body), stretched to the size it is used at.
 * In the icon's 24-unit grid the folder spans x 2..22, y 4..20, so its aspect is
 * [com.subspace.stickercreator.data.FOLDER_ICON_ASPECT].
 */
object FolderShape : Shape {
    private const val PATH =
        "M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z"
    /** Bounds of the folder in the 24-unit grid. */
    const val LEFT = 2f
    const val TOP = 4f
    const val WIDTH = 20f
    const val HEIGHT = 16f

    /** The folder outline filling [size]. */
    fun path(size: Size): Path {
        val p = PathParser().parsePathString(PATH).toPath()
        p.transform(Matrix().apply {
            scale(size.width / WIDTH, size.height / HEIGHT)
            translate(-LEFT, -TOP)
        })
        return p
    }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(path(size))
}
