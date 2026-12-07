package com.expressive.voicerecorder.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.expressive.voicerecorder.audio.WaveformUtils
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.ui.theme.MorphPolygonShape
import kotlin.math.roundToInt

/**
 * Hero Material 3 Expressive voice-reactive morphing orb.
 * Smoothly morphs between MaterialShapes.Circle and MaterialShapes.Cookie9Sided
 * driven by microphone RMS level and MotionScheme.expressive() spring physics.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VoiceReactiveMorphOrb(
    level: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    content: @Composable () -> Unit
) {
    val morph = remember {
        Morph(
            start = MaterialShapes.Circle,
            end = MaterialShapes.Cookie9Sided
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "orbRotation")
    val slowSpin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbSpin"
    )

    val morphProgress by animateFloatAsState(
        targetValue = if (isActive) (0.25f + level * 0.75f).coerceIn(0f, 1f) else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "orbMorphProgress"
    )

    val scale by animateFloatAsState(
        targetValue = if (isActive) 0.94f + level * 0.20f else 0.90f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "orbScale"
    )

    val containerColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "orbColor"
    )

    val haloColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.16f + level * 0.14f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "haloColor"
    )

    val dynamicShape = remember(morph, morphProgress, slowSpin, isActive) {
        MorphPolygonShape(
            morph = morph,
            progress = morphProgress,
            rotationDegrees = if (isActive) slowSpin else 0f
        )
    }

    Box(
        modifier = modifier.size(size + 36.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size + 24.dp)
                .scale(if (isActive) 1.0f + level * 0.18f else 0.94f)
                .clip(dynamicShape)
                .background(haloColor)
        )
        Box(
            modifier = Modifier
                .size(size)
                .scale(scale)
                .clip(dynamicShape)
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

/**
 * Live scrolling waveform for the recording studio with bookmark markers.
 */
@Composable
fun LiveWaveformCanvas(
    peaks: List<Float>,
    bookmarks: List<BookmarkMarker>,
    elapsedMs: Long,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val activeColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val bookmarkColor = MaterialTheme.colorScheme.tertiary

    Canvas(modifier = modifier) {
        val barCount = 56
        val displayPeaks = if (peaks.isEmpty()) {
            List(barCount) { 0.08f }
        } else {
            val tail = peaks.takeLast(barCount)
            List((barCount - tail.size).coerceAtLeast(0)) { 0.06f } + tail
        }

        val totalWidth = size.width
        val slotWidth = totalWidth / barCount
        val barWidth = (slotWidth * 0.56f).coerceAtLeast(3.dp.toPx())
        val centerY = size.height / 2f
        val maxHalfHeight = (size.height * 0.44f).coerceAtLeast(8.dp.toPx())

        drawLine(
            color = trackColor,
            start = Offset(0f, centerY),
            end = Offset(totalWidth, centerY),
            strokeWidth = 1.5.dp.toPx()
        )

        displayPeaks.forEachIndexed { index, rawPeak ->
            val peak = rawPeak.coerceIn(0.06f, 1f)
            val halfH = maxHalfHeight * peak
            val x = index * slotWidth + (slotWidth - barWidth) / 2f
            val alpha = 0.42f + 0.58f * (index.toFloat() / barCount)
            drawRoundRect(
                color = activeColor.copy(alpha = alpha),
                topLeft = Offset(x, centerY - halfH),
                size = Size(barWidth, halfH * 2f),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }

        if (elapsedMs > 0L && bookmarks.isNotEmpty()) {
            val windowMs = barCount * 45L
            val windowStart = (elapsedMs - windowMs).coerceAtLeast(0L)
            bookmarks.forEach { marker ->
                if (marker.timestampMs in windowStart..elapsedMs) {
                    val frac = ((marker.timestampMs - windowStart).toFloat() / windowMs.coerceAtLeast(1L))
                        .coerceIn(0f, 1f)
                    val x = frac * totalWidth
                    drawLine(
                        color = bookmarkColor,
                        start = Offset(x, 4.dp.toPx()),
                        end = Offset(x, size.height - 4.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = bookmarkColor,
                        radius = 4.dp.toPx(),
                        center = Offset(x, 6.dp.toPx())
                    )
                }
            }
        }
    }
}

/**
 * Compact waveform preview used inside Library cards.
 */
@Composable
fun MiniWaveformPreview(
    peaks: List<Float>,
    progress: Float?,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.outlineVariant
    val barCount = 40
    val normalized = remember(peaks) { WaveformUtils.resamplePeaks(peaks, barCount) }

    Canvas(modifier = modifier) {
        val slotWidth = size.width / barCount
        val barWidth = (slotWidth * 0.55f).coerceAtLeast(2.dp.toPx())
        val centerY = size.height / 2f
        val maxHalf = size.height * 0.45f

        normalized.forEachIndexed { idx, peak ->
            val frac = idx.toFloat() / barCount
            val isPlayed = progress != null && frac <= progress
            val halfH = (maxHalf * peak).coerceAtLeast(2.dp.toPx())
            val x = idx * slotWidth + (slotWidth - barWidth) / 2f
            drawRoundRect(
                color = if (isPlayed) activeColor else inactiveColor,
                topLeft = Offset(x, centerY - halfH),
                size = Size(barWidth, halfH * 2f),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

/**
 * Interactive Material 3 Expressive Wavy audio scrubber with bookmark pins.
 * Uses official LinearWavyProgressIndicator (wave amplitude animates when playing)
 * combined with direct tap and horizontal drag seeking.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavyAudioScrubber(
    progress: Float,
    durationMs: Long,
    isPlaying: Boolean,
    bookmarks: List<BookmarkMarker>,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeProgress = progress.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val amplitude by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "wavyAmplitude"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSeekFraction(frac)
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                ) { change, _ ->
                    change.consume()
                    val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val strokePx = with(density) { 4.dp.toPx() }

        LinearWavyProgressIndicator(
            progress = { safeProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            stroke = Stroke(width = strokePx, cap = StrokeCap.Round),
            trackStroke = Stroke(width = strokePx, cap = StrokeCap.Round),
            amplitude = { amplitude },
            wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength
        )

        if (durationMs > 0L) {
            bookmarks.forEach { marker ->
                val markerFrac = (marker.timestampMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val xPx = (markerFrac * widthPx).roundToInt()
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset(x = (xPx - 4).coerceAtLeast(0), y = -12) }
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary)
                )
            }
        }

        // Thumb indicator for clear scrub affordance
        val thumbSizePx = with(density) { 14.dp.toPx() }
        val thumbX = (safeProgress * (widthPx - thumbSizePx)).roundToInt().coerceAtLeast(0)
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(x = thumbX, y = 0) }
                .size(14.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}
