package ai.antigem.archer.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private data class FloatingGlobePoint(
    val baseX: Float,
    val baseY: Float,
    val baseZ: Float,
    val theta: Float,
    val phiRatio: Float
)

/**
 * 3D Holographic Floating Globe Orb Canvas matching the Main 3D Globe:
 * `MatrixGreen`, `CyberCyan`, and `ParticleGold` with 3D Fibonacci sphere particle field,
 * spherical harmonic wave displacement, sonic energy wave rings, and 360° sinusoidal voice waveform.
 */
@Composable
fun FloatingGlobe3DOrb(
    size: Dp,
    isActiveVoice: Boolean = false,
    isSpeaking: Boolean = false,
    isListening: Boolean = false,
    isThinking: Boolean = false,
    rmsLevel: Float = 0f,
    modifier: Modifier = Modifier
) {
    val active = isActiveVoice || isSpeaking || isListening || isThinking || rmsLevel > 0.05f
    val infiniteTransition = rememberInfiniteTransition(label = "floating_globe_transition")

    val fibonacciPoints = remember {
        val count = 96
        val goldenAngle = (PI * (3.0 - sqrt(5.0))).toFloat()
        List(count) { i ->
            val y = 1f - (i.toFloat() / (count - 1).toFloat()) * 2f
            val rAtY = sqrt((1f - y * y).coerceAtLeast(0f))
            val theta = goldenAngle * i
            FloatingGlobePoint(
                baseX = cos(theta) * rAtY,
                baseY = y,
                baseZ = sin(theta) * rAtY,
                theta = theta,
                phiRatio = i.toFloat() / count.toFloat()
            )
        }
    }

    val rotationAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (active) 4800 else 9600,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "floating_globe_rotation"
    )

    val harmonicWavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (active) 880 else 2200,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "floating_globe_wave_phase"
    )

    val hudOrbitDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "floating_globe_hud_orbit"
    )

    val counterOrbitDeg by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "floating_globe_counter_orbit"
    )

    val wavePulse by infiniteTransition.animateFloat(
        initialValue = 0.91f,
        targetValue = if (active) 1.18f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (active) 340 else 1500,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floating_globe_pulse"
    )

    val sonicWaveProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (active) 1050 else 2300,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "floating_sonic_wave"
    )

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
        val baseRadius = this.size.minDimension * 0.32f
        val rmsBoost = 1f + rmsLevel * 0.28f
        val sphereRadius = baseRadius * (wavePulse * rmsBoost).coerceIn(0.90f, 1.22f)

        // 1. Deep Holographic Emerald-Cyan Plasma Aura & Core
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    MatrixGreen.copy(alpha = if (active) 0.54f else 0.38f),
                    CyberCyan.copy(alpha = if (active) 0.38f else 0.26f),
                    Color(0xFF042B18).copy(alpha = 0.35f),
                    Color.Transparent
                ),
                center = center,
                radius = baseRadius * 1.54f
            ),
            radius = baseRadius * 1.54f,
            center = center
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFE0FFFF).copy(alpha = if (active) 0.98f else 0.90f),
                    CyberCyan.copy(alpha = if (active) 0.82f else 0.68f),
                    MatrixGreen.copy(alpha = 0.50f),
                    Color(0xFF031B12).copy(alpha = 0.92f)
                ),
                center = center,
                radius = sphereRadius * 0.96f
            ),
            radius = sphereRadius * 0.96f,
            center = center
        )

        // 2. Expanding Sonic Energy Wave Rings & 360° Sinusoidal Voice Waveform
        if (active) {
            val waveColors = listOf(MatrixGreen, CyberCyan, ParticleGold)
            for (wIdx in 0..2) {
                val phase = (sonicWaveProgress + wIdx * 0.33f) % 1f
                val fade = (1f - phase).coerceIn(0f, 1f)
                val ringRadius = baseRadius * (0.98f + phase * (0.50f + rmsLevel * 0.18f))
                drawCircle(
                    color = waveColors[wIdx].copy(alpha = (0.72f * fade).coerceIn(0f, 0.88f)),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = (1.1f + fade * 1.6f).dp.toPx())
                )
            }

            val wavePath = Path()
            val waveSteps = 54
            val dynamicWaveAmp = (3.0f + rmsLevel * 7.8f + (if (isSpeaking) 2.5f else 1.2f)).dp.toPx()
            for (s in 0..waveSteps) {
                val angle = (2.0 * PI * s / waveSteps).toFloat()
                val mod1 = sin(angle * 8f + harmonicWavePhase * 2.2f)
                val mod2 = cos(angle * 5f - harmonicWavePhase * 1.5f)
                val rWave = sphereRadius * 1.06f + (mod1 * 0.65f + mod2 * 0.35f) * dynamicWaveAmp
                val wx = center.x + cos(angle) * rWave
                val wy = center.y + sin(angle) * rWave
                if (s == 0) wavePath.moveTo(wx, wy) else wavePath.lineTo(wx, wy)
            }
            wavePath.close()
            drawPath(
                path = wavePath,
                brush = Brush.sweepGradient(
                    colors = listOf(
                        MatrixGreen.copy(alpha = 0.90f),
                        CyberCyan.copy(alpha = 0.94f),
                        ParticleGold.copy(alpha = 0.88f),
                        CyberCyan.copy(alpha = 0.94f),
                        MatrixGreen.copy(alpha = 0.90f)
                    ),
                    center = center
                ),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // 3. Counter-Rotating 3D Tactical HUD Radar Rings
        rotate(degrees = hudOrbitDeg, pivot = center) {
            val arcRadius = baseRadius * 1.15f
            val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
            val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
            for (a in 0 until 4) {
                val arcColor = when (a) {
                    0 -> MatrixGreen.copy(alpha = 0.80f)
                    1 -> CyberCyan.copy(alpha = 0.80f)
                    2 -> ParticleGold.copy(alpha = 0.76f)
                    else -> CyberCyan.copy(alpha = 0.80f)
                }
                drawArc(
                    color = arcColor,
                    startAngle = a * 90f + 10f,
                    sweepAngle = 54f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        rotate(degrees = counterOrbitDeg, pivot = center) {
            val innerArcR = baseRadius * 1.07f
            val innerTopLeft = Offset(center.x - innerArcR, center.y - innerArcR)
            val innerSize = Size(innerArcR * 2f, innerArcR * 2f)
            for (b in 0 until 6) {
                drawArc(
                    color = if (b % 2 == 0) CyberCyan.copy(alpha = 0.55f) else MatrixGreen.copy(alpha = 0.55f),
                    startAngle = b * 60f + 8f,
                    sweepAngle = 30f,
                    useCenter = false,
                    topLeft = innerTopLeft,
                    size = innerSize,
                    style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // 4. 3D Fibonacci Sphere with Amplified Spherical Harmonic Wave Displacement
        val cosRotY = cos(rotationAngle)
        val sinRotY = sin(rotationAngle)
        val tiltX = 0.24f
        val cosTiltX = cos(tiltX)
        val sinTiltX = sin(tiltX)

        val waveAmplitude = when {
            isSpeaking -> 0.175f + rmsLevel * 0.20f
            isListening -> 0.145f + rmsLevel * 0.18f
            active -> 0.11f
            else -> 0.025f
        }

        for (idx in fibonacciPoints.indices) {
            val pt = fibonacciPoints[idx]
            val xRotY = pt.baseX * cosRotY + pt.baseZ * sinRotY
            val zRotY = -pt.baseX * sinRotY + pt.baseZ * cosRotY
            val y3d = pt.baseY * cosTiltX - zRotY * sinTiltX
            val z3d = pt.baseY * sinTiltX + zRotY * cosTiltX
            val x3d = xRotY

            val primaryHarmonic = sin(pt.theta * 5f + harmonicWavePhase * 1.4f) *
                cos(pt.phiRatio * 14f - harmonicWavePhase * 1.2f)
            val secondaryHarmonic = sin(pt.theta * 9f - harmonicWavePhase * 2.1f) * 0.42f
            val harmonicWave = 1f + waveAmplitude * (primaryHarmonic + secondaryHarmonic)

            val perspective = 2.6f / (2.6f - z3d * 0.55f)
            val effectiveRadius = sphereRadius * harmonicWave * perspective * 0.93f

            val projX = center.x + x3d * effectiveRadius
            val projY = center.y + y3d * effectiveRadius
            val depthNormalized = ((z3d + 1f) * 0.5f).coerceIn(0.16f, 1f)
            val dotRadius = (0.75f + depthNormalized * 1.25f).dp.toPx()

            val particleColor = when {
                x3d < -0.20f && y3d > -0.65f && y3d < 0.68f -> {
                    ParticleGold.copy(alpha = (0.30f + depthNormalized * 0.70f).coerceIn(0.2f, 1f))
                }
                x3d < -0.04f && idx % 2 == 0 -> {
                    MatrixGreen.copy(alpha = (0.28f + depthNormalized * 0.70f).coerceIn(0.2f, 0.96f))
                }
                else -> {
                    CyberCyan.copy(alpha = (0.32f + depthNormalized * 0.68f).coerceIn(0.22f, 1f))
                }
            }

            drawCircle(
                color = particleColor,
                radius = dotRadius,
                center = Offset(projX, projY)
            )
        }
    }
}

/**
 * Draggable in-app floating 3D Holographic Globe Avatar.
 */
@Composable
fun Draggable3DGlobeAvatar(
    isSpeaking: Boolean,
    isListening: Boolean,
    isThinking: Boolean,
    rmsLevel: Float,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .size(76.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    offsetX += dragAmount.x
                    offsetY += dragAmount.y
                }
            }
            .clip(CircleShape)
            .clickable { onTap() }
    ) {
        FloatingGlobe3DOrb(
            size = 76.dp,
            isActiveVoice = isSpeaking || isListening || isThinking,
            isSpeaking = isSpeaking,
            isListening = isListening,
            isThinking = isThinking,
            rmsLevel = rmsLevel
        )
    }
}
