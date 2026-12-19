package com.example.miplayerv13.ui.liquidglass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Gestor de gestos interactivos para Liquid Glass.
 * Detecta toques, desplazamientos y liberaciones fluidas sin interferir
 * con el árbol de accesibilidad ni bloquear eventos padre salvo durante el arrastre.
 */
suspend fun PointerInputScope.inspectLiquidGestures(
    onDragStart: (down: PointerInputChange) -> Unit = {},
    onDragEnd: (change: PointerInputChange) -> Unit = {},
    onDragCancel: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit
) {
    awaitEachGesture {
        val initialDown = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val down = awaitFirstDown(requireUnconsumed = false)
        val drag = initialDown

        onDragStart(down)
        onDrag(drag, Offset.Zero)

        val upEvent = awaitPointerDrag(drag.id) { change ->
            onDrag(change, change.positionChange())
        }

        if (upEvent == null) {
            onDragCancel()
        } else {
            onDragEnd(upEvent)
        }
    }
}

private suspend inline fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitPointerDrag(
    pointerId: PointerId,
    onDrag: (PointerInputChange) -> Unit
): PointerInputChange? {
    val isPointerUp = currentEvent.changes.fastFirstOrNull { it.id == pointerId }?.pressed != true
    if (isPointerUp) return null

    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val dragEvent = event.changes.fastFirstOrNull { it.id == pointer } ?: return null
        if (dragEvent.changedToUpIgnoreConsumed()) {
            return dragEvent
        }
        val hasMoved = dragEvent.previousPosition != dragEvent.position
        if (hasMoved) {
            onDrag(dragEvent)
        }
        pointer = dragEvent.id
    }
}

/**
 * Resaltado cáustico especular interactivo (Interactive Highlight).
 * Hace que la luz de refracción del cristal líquido siga la punta del dedo
 * con dinámicas de muelle (spring).
 */
@Stable
class InteractiveHighlight(
    val animationScope: CoroutineScope,
    val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset }
) {
    private val pressProgressAnimationSpec = spring<Float>(dampingRatio = 0.6f, stiffness = 300f, visibilityThreshold = 0.001f)
    private val positionAnimationSpec = spring(dampingRatio = 0.55f, stiffness = 300f, visibilityThreshold = Offset.VisibilityThreshold)

    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val positionAnimation = Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

    private var startPosition by mutableStateOf(Offset.Zero)

    val pressProgress: Float get() = pressProgressAnimation.value
    val offset: Offset get() = positionAnimation.value - startPosition
    val currentPosition: Offset get() = positionAnimation.value

    val modifier: Modifier = Modifier.drawWithContent {
        drawContent()
        val progress = pressProgressAnimation.value
        if (progress > 0.001f) {
            val center = position(size, positionAnimation.value)
            val causticRadius = (size.minDimension * 1.4f).coerceAtLeast(40.dp.toPx())

            // Destello especular radial que viaja bajo el dedo (compatible claro y oscuro)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = (0.16f * progress).coerceIn(0f, 1f)),
                        Color.White.copy(alpha = (0.05f * progress).coerceIn(0f, 1f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = causticRadius
                ),
                radius = causticRadius,
                center = center
            )

            // Velo de brillo sutil en toda la superficie
            drawRect(
                color = Color.White.copy(alpha = (0.03f * progress).coerceIn(0f, 1f))
            )
        }
    }

    val gestureModifier: Modifier = Modifier.pointerInput(animationScope) {
        inspectLiquidGestures(
            onDragStart = { down ->
                startPosition = down.position
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
                    launch { positionAnimation.snapTo(startPosition) }
                }
            },
            onDragEnd = {
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                    launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                }
            },
            onDragCancel = {
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                    launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                }
            }
        ) { change, _ ->
            animationScope.launch {
                positionAnimation.snapTo(change.position)
            }
        }
    }
}

/**
 * Animación de arrastre amortiguado con inercia y viscosidad (Damped Drag Animation).
 * Para pestañas flotantes, barras deslizantes e indicadores de reproducción.
 */
@Stable
class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float = 0.001f,
    val initialScale: Float = 1f,
    val pressedScale: Float = 1.32f,
    val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit = {},
    val onDragStopped: DampedDragAnimation.() -> Unit = {},
    val onDrag: DampedDragAnimation.(dragAmount: Offset) -> Unit = {}
) {
    private val valueAnimationSpec = spring<Float>(1f, 1000f, visibilityThreshold)
    private val velocityAnimationSpec = spring<Float>(0.5f, 300f, visibilityThreshold * 10f)
    private val pressProgressAnimationSpec = spring<Float>(0.6f, 400f, 0.001f)
    private val scaleXAnimationSpec = spring<Float>(0.6f, 250f, 0.001f)
    private val scaleYAnimationSpec = spring<Float>(0.7f, 250f, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)

    private val velocityTracker = VelocityTracker()

    val value: Float get() = valueAnimation.value
    val progress: Float get() = if (valueRange.endInclusive == valueRange.start) 0f else (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    val modifier: Modifier = Modifier.pointerInput(Unit) {
        inspectLiquidGestures(
            onDragStart = { down ->
                onDragStarted(down.position)
                press()
            },
            onDragEnd = {
                onDragStopped()
                release()
            },
            onDragCancel = {
                onDragStopped()
                release()
            }
        ) { _, dragAmount ->
            onDrag(dragAmount)
        }
    }

    fun press() {
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
        }
    }

    fun updateValue(value: Float) {
        val clamped = value.coerceIn(valueRange)
        animationScope.launch {
            launch {
                valueAnimation.animateTo(clamped, valueAnimationSpec) {
                    updateVelocity()
                }
            }
        }
    }

    fun animateToValue(value: Float) {
        val clamped = value.coerceIn(valueRange)
        animationScope.launch {
            press()
            launch { valueAnimation.animateTo(clamped, valueAnimationSpec) }
            if (velocity != 0f) {
                launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
            }
            release()
        }
    }

    private fun updateVelocity() {
        velocityTracker.addPosition(System.currentTimeMillis(), Offset(value, 0f))
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
        val targetVel = velocityTracker.calculateVelocity().x / span
        animationScope.launch {
            velocityAnimation.animateTo(targetVel, velocityAnimationSpec)
        }
    }
}

/**
 * Modificador de física de cristal líquido real (viscous drag tanh + directional stretch).
 * Permite que cualquier elemento reaccione de forma táctil como un fluido viscoelástico,
 * estirándose en la dirección del dedo mediante la función tanh() y conservando volumen.
 */
internal fun GraphicsLayerScope.applyLiquidElasticTransform(
    highlight: InteractiveHighlight,
    elasticity: Float = 1.0f,
    maxDragDp: Float = 6f
) {
    val width = size.width
    val height = size.height
    if (width <= 0f || height <= 0f) return

    val progress = highlight.pressProgress
    val scale = lerp(1f, 1f + (maxDragDp.dp.toPx() * elasticity) / height, progress)

    // Resistencia no lineal con tanh para emular tensión superficial de líquido
    val maxOffset = size.minDimension * 0.35f * elasticity
    val initialDerivative = 0.08f
    val offset = highlight.offset

    translationX = maxOffset * tanh(initialDerivative * offset.x / maxOffset.coerceAtLeast(1f))
    translationY = maxOffset * tanh(initialDerivative * offset.y / maxOffset.coerceAtLeast(1f))

    // Deformación elástica según el ángulo polar (atan2)
    val maxDragScale = (maxDragDp.dp.toPx() * elasticity) / height
    val offsetAngle = atan2(offset.y, offset.x)

    val stretchX = maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension.coerceAtLeast(1f)) * (width / height).coerceAtMost(1f)
    val stretchY = maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension.coerceAtLeast(1f)) * (height / width).coerceAtMost(1f)

    scaleX = (scale + stretchX).coerceIn(0.85f, 1.25f)
    scaleY = (scale + stretchY).coerceIn(0.85f, 1.25f)
}

fun Modifier.liquidInteractivePhysics(
    highlight: InteractiveHighlight,
    elasticity: Float = 1.0f,
    maxDragDp: Float = 6f
): Modifier = this
    .then(highlight.modifier)
    .then(highlight.gestureModifier)
    .graphicsLayer {
        applyLiquidElasticTransform(
            highlight = highlight,
            elasticity = elasticity,
            maxDragDp = maxDragDp
        )
    }

@Composable
fun rememberInteractiveHighlight(): InteractiveHighlight {
    val scope = rememberCoroutineScope()
    return remember(scope) {
        InteractiveHighlight(animationScope = scope)
    }
}
