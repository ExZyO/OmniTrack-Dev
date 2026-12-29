package com.omnitrack.app.ui.screens.detail.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Reusable Poweramp-style pull-down-to-step-back physics modifier.
 * Arms strictly when the child scroll container is at the top of its scroll range.
 */
fun Modifier.powerampPullDownToBack(
    isAtTop: () -> Boolean,
    onBack: () -> Unit,
    dismissThresholdDp: Dp = 76.dp
): Modifier = composed {
    val latestIsAtTop by rememberUpdatedState(isAtTop)
    val latestOnBack by rememberUpdatedState(onBack)
    val density = LocalDensity.current
    val dismissRawPx = remember(density, dismissThresholdDp) { with(density) { (dismissThresholdDp * 1.10f).toPx() } }
    val deadZonePx = remember(density) { with(density) { 8.dp.toPx() } }
    val flickVelocityPx = remember(density) { with(density) { 340.dp.toPx() } }
    val scope = rememberCoroutineScope()

    val offsetY = remember { Animatable(0f) }

    this
        .pointerInput(dismissRawPx, deadZonePx, flickVelocityPx) {
            val touchSlop = viewConfiguration.touchSlop
            val velocityTracker = VelocityTracker()
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                val startPos = down.position
                val startedAtTop = latestIsAtTop()
                var lockMode = 0
                var lastRawPull = 0f
                velocityTracker.resetTracking()
                velocityTracker.addPosition(down.uptimeMillis, startPos)

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                    if (change.changedToUpIgnoreConsumed()) {
                        if (lockMode == 1) {
                            change.consume()
                            val vy = velocityTracker.calculateVelocity().y
                            val shouldDismiss = lastRawPull >= dismissRawPx ||
                                (lastRawPull >= deadZonePx && vy >= flickVelocityPx)
                            if (shouldDismiss) {
                                scope.launch { offsetY.snapTo(0f) }
                                latestOnBack()
                            } else {
                                scope.launch {
                                    offsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                                    )
                                }
                            }
                        }
                        break
                    }
                    if (event.changes.count { it.pressed } > 1) {
                        if (lockMode == 1) {
                            scope.launch { offsetY.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
                        }
                        break
                    }

                    val dx = change.position.x - startPos.x
                    val dy = change.position.y - startPos.y
                    if (lockMode == 0) {
                        if (startedAtTop && latestIsAtTop() && dy > touchSlop && dy > kotlin.math.abs(dx) * 0.90f) {
                            lockMode = 1
                        } else if ((kotlin.math.abs(dx) > touchSlop * 1.35f && kotlin.math.abs(dx) > dy) || dy < -touchSlop || !startedAtTop) {
                            lockMode = 2
                        }
                    }
                    if (lockMode == 1) {
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val rawPull = (dy - touchSlop).coerceAtLeast(0f)
                        lastRawPull = rawPull
                        val visualY = rawPull * 0.62f
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { offsetY.snapTo(visualY) }
                    }
                }
            }
        }
        .graphicsLayer {
            val safeY = offsetY.value.coerceAtLeast(0f)
            translationY = safeY
            val scale = (1f - (safeY / 1100f * 0.10f)).coerceIn(0.90f, 1f)
            scaleX = scale
            scaleY = scale
            alpha = (1f - (safeY / 900f * 0.30f)).coerceIn(0.70f, 1f)
        }
}

/**
 * In-window bottom sheet overlay rendered inside the Activity window (NOT a separate Dialog/ModalBottomSheet window),
 * ensuring Android Back gestures, Detail navHistory stack, and Poweramp pull-down gestures all step back 1 layer cleanly.
 */
@Composable
fun InWindowBottomSheet(
    onDismiss: () -> Unit,
    isAtTop: () -> Boolean = { true },
    maxHeightFraction: Float = 0.92f,
    wrapHeightMax: Dp? = null,
    showDragHandle: Boolean = true,
    containerColor: Color = AmoledBlack,
    backgroundContent: (@Composable BoxScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val handleScope = rememberCoroutineScope()
    val handleDensity = LocalDensity.current
    val handleDismissPx = remember(handleDensity) { with(handleDensity) { 68.dp.toPx() } }
    val handleFlickPx = remember(handleDensity) { with(handleDensity) { 340.dp.toPx() } }
    val handleDragAnim = remember { Animatable(0f) }

    BackHandler(enabled = true) { onDismiss() }

    Box(modifier = modifier.fillMaxSize()) {
        // Translucent backdrop scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                initialOffsetY = { it / 2 },
                animationSpec = tween(220)
            ) + fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val sizeModifier = if (wrapHeightMax != null) {
                Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .heightIn(max = wrapHeightMax)
            } else {
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(maxHeightFraction)
            }

            val containerModifier = sizeModifier
                .graphicsLayer { translationY = handleDragAnim.value.coerceAtLeast(0f) }
                .powerampPullDownToBack(isAtTop = isAtTop, onBack = onDismiss)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(containerColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {} // absorb clicks so scrim behind doesn't trigger
                )

            Box(modifier = containerModifier) {
                backgroundContent?.invoke(this)
                val columnModifier = if (wrapHeightMax != null) {
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                } else {
                    Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                }
                Column(modifier = columnModifier) {
                    if (showDragHandle) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(Unit) {
                                    val tracker = VelocityTracker()
                                    var rawY = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            tracker.resetTracking()
                                            rawY = 0f
                                        },
                                        onDragEnd = {
                                            val vy = tracker.calculateVelocity().y
                                            val cur = handleDragAnim.value
                                            if (cur >= handleDismissPx || (cur > 12f && vy >= handleFlickPx)) {
                                                handleScope.launch { handleDragAnim.snapTo(0f) }
                                                onDismiss()
                                            } else {
                                                handleScope.launch {
                                                    handleDragAnim.animateTo(
                                                        0f,
                                                        tween(220, easing = FastOutSlowInEasing)
                                                    )
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            handleScope.launch {
                                                handleDragAnim.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
                                            }
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            rawY += dragAmount
                                            tracker.addPosition(change.uptimeMillis, Offset(0f, rawY))
                                            val next = (handleDragAnim.value + dragAmount * 0.78f).coerceAtLeast(0f)
                                            handleScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                handleDragAnim.snapTo(next)
                                            }
                                        }
                                    )
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 38.dp, height = 4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.24f))
                            )
                        }
                    }
                    Box(
                        modifier = if (wrapHeightMax != null) {
                            Modifier.fillMaxWidth()
                        } else {
                            Modifier.weight(1f).fillMaxWidth()
                        }
                    ) {
                        content()
                    }
                }
            }
        }
    }
}
