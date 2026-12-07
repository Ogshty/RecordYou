package com.expressive.voicerecorder.ui.theme

import android.graphics.Matrix as AndroidMatrix
import android.graphics.Path as AndroidPath
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath

/**
 * Wraps an AndroidX Graphics [Morph] into a Compose [Shape] scaled to the target bounds.
 * MaterialShapes polygons live in normalized [0..1] space, so scaling by (width, height)
 * aligns the morphed outline cleanly to the composable size.
 */
class MorphPolygonShape(
    private val morph: Morph,
    private val progress: Float,
    private val rotationDegrees: Float = 0f
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val androidPath = AndroidPath()
        morph.toPath(progress = progress.coerceIn(0f, 1f), path = androidPath)
        val matrix = AndroidMatrix().apply {
            if (rotationDegrees != 0f) {
                postRotate(rotationDegrees, 0.5f, 0.5f)
            }
            postScale(size.width, size.height)
        }
        androidPath.transform(matrix)
        return Outline.Generic(androidPath.asComposePath())
    }
}

/**
 * Converts a single normalized [RoundedPolygon] (e.g. from MaterialShapes) into a Compose [Shape].
 */
class NormalizedPolygonShape(
    private val polygon: RoundedPolygon
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val androidPath = polygon.toPath()
        val matrix = AndroidMatrix().apply {
            postScale(size.width, size.height)
        }
        androidPath.transform(matrix)
        return Outline.Generic(androidPath.asComposePath())
    }
}
