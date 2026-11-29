package com.drdisagree.xmorphclock.ui.home

import android.graphics.RectF
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.drdisagree.xmorphclock.R
import com.drdisagree.xmorphclock.domain.editor.FaceComposer
import com.drdisagree.xmorphclock.domain.editor.ItemSnapper
import com.drdisagree.xmorphclock.domain.editor.LockTarget
import com.drdisagree.xmorphclock.domain.editor.WidgetGrids
import com.drdisagree.xmorphclock.domain.model.Composition
import com.drdisagree.xmorphclock.domain.model.FaceAlign
import com.drdisagree.xmorphclock.domain.model.FaceGrid
import com.drdisagree.xmorphclock.domain.model.FacePlacement
import com.drdisagree.xmorphclock.domain.model.ItemBounds
import com.drdisagree.xmorphclock.domain.model.ItemState
import com.drdisagree.xmorphclock.domain.model.LockscreenAffordance
import com.drdisagree.xmorphclock.domain.model.ShortcutSlot
import com.drdisagree.xmorphclock.domain.model.SnapResult
import com.drdisagree.xmorphclock.ui.components.AppIcon
import com.drdisagree.xmorphclock.ui.components.LocalClockGeometry
import com.drdisagree.xmorphclock.ui.theme.Accent
import com.drdisagree.xmorphclock.ui.theme.OnInk
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class ResizeHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    LEFT,
    RIGHT,
    TOP,
    BOTTOM
}

@Composable
fun BoxScope.ItemOverlay(
    extents: Map<String, RectF>,
    composition: Composition,
    itemState: ItemState,
    gridWidgetIds: Set<Int>,
    inlineWidgetIds: Set<Int>,
    activeTarget: LockTarget?,
    activeShortcutSlot: ShortcutSlot,
    shortcutLeft: LockscreenAffordance,
    shortcutRight: LockscreenAffordance,
    isAod: Boolean,
    isClockAnalog: Boolean = false,
    clockPlacement: FacePlacement = FacePlacement(),
    unit: Float,
    frameLeft: Float,
    frameTop: Float,
    width: Float,
    height: Float,
    settled: Boolean = true,
    onGestureStart: (LockTarget) -> Unit = {},
    onSelectTarget: (LockTarget?, ShortcutSlot?, Boolean) -> Unit,
    onDrag: (Map<LockTarget, Pair<Float, Float>>, Boolean, Boolean) -> Unit,
    onClockTransform: (ItemState, Float, Float, Float, FacePlacement?) -> Unit,
    onGridSizeChange: (ItemState, Int, Int) -> Unit,
    onInlineRowsChange: (ItemState, Int) -> Unit,
    onDragEnd: () -> Unit,
    onToggleWidgetsPosition: () -> Unit,
    onSelectWidgetItem: (Int) -> Unit = {},
    onMeasured: (Map<Int, ItemBounds>, Float, Float, Map<ItemState, Float>, Map<ItemState, Float>) -> Unit
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val pad = with(density) { BOX_PAD.toPx() }
    val slotGap = with(density) { SLOT_GAP.toPx() }
    val edgePadPx = with(density) { FRAME_EDGE_PAD.toPx() }
    val gridSlotH = with(density) { GRID_PLACEHOLDER_HEIGHT.toPx() }
    val inlineSlotH = with(density) { INLINE_PLACEHOLDER_HEIGHT.toPx() }
    val minTouch = with(density) { MIN_TOUCH_SIZE.toPx() }
    val minShortcutPx = with(density) { SHORTCUT_MIN_SIZE.toPx() }
    val maxShortcutPx = with(density) { SHORTCUT_MAX_SIZE.toPx() }
    val handleOuterPx = with(density) { HANDLE_HIT_OUTER.toPx() }
    val handleInnerPx = with(density) { HANDLE_HIT_INNER.toPx() }
    val pillHalfSpanPx = with(density) { HANDLE_PILL_HALF_SPAN.toPx() }

    val shortcutSize = (width * SHORTCUT_WIDTH_RATIO).coerceIn(minShortcutPx, maxShortcutPx)
    val shortcutBottom = (height * SHORTCUT_BOTTOM_RATIO).coerceAtLeast(edgePadPx)
    val shortcutSide = (width * SHORTCUT_SIDE_RATIO).coerceAtLeast(edgePadPx)
    val leftShortcutRect = remember(width, height, shortcutSize, shortcutBottom, shortcutSide) {
        if (width <= 0f || height <= 0f) null
        else RectF(
            shortcutSide,
            height - shortcutBottom - shortcutSize,
            shortcutSide + shortcutSize,
            height - shortcutBottom
        )
    }
    val rightShortcutRect = remember(width, height, shortcutSize, shortcutBottom, shortcutSide) {
        if (width <= 0f || height <= 0f) null
        else RectF(
            width - shortcutSide - shortcutSize,
            height - shortcutBottom - shortcutSize,
            width - shortcutSide,
            height - shortcutBottom
        )
    }

    val clockItemId = composition.clockItem?.id
    val partitioned = remember(extents, gridWidgetIds, inlineWidgetIds, clockItemId, unit, frameLeft, frameTop) {
        var clockUnion: RectF? = null
        var gridUnion: RectF? = null
        var inlineUnion: RectF? = null
        val perItemRaw = if (unit > 0f) HashMap<Int, RectF>() else null
        extents.forEach { (id, rect) ->
            if (FaceComposer.isClockLayer(id)) {
                val cur = clockUnion
                if (cur == null) clockUnion = RectF(rect) else cur.union(rect)
            } else {
                val itemId = FaceComposer.itemOf(id)
                if (itemId != null) {
                    if (itemId in gridWidgetIds) {
                        val cur = gridUnion
                        if (cur == null) gridUnion = RectF(rect) else cur.union(rect)
                    }
                    if (itemId in inlineWidgetIds) {
                        val cur = inlineUnion
                        if (cur == null) inlineUnion = RectF(rect) else cur.union(rect)
                    }
                    if (perItemRaw != null) {
                        val curItem = perItemRaw[itemId]
                        if (curItem == null) perItemRaw[itemId] = RectF(rect) else curItem.union(rect)
                    }
                }
            }
        }
        val boundsById = if (unit <= 0f || perItemRaw == null) {
            emptyMap()
        } else {
            val out = HashMap<Int, ItemBounds>(perItemRaw.size + 1)
            if (clockItemId != null && clockUnion != null) {
                out[clockItemId] = clockUnion.toBounds(frameLeft, frameTop, unit)
            }
            perItemRaw.forEach { (itemId, rect) ->
                out[itemId] = rect.toBounds(frameLeft, frameTop, unit)
            }
            out
        }
        PartitionedExtents(clockUnion, gridUnion, inlineUnion, boundsById)
    }
    val itemBounds = partitioned.itemBounds
    val shortcutRowTop = minOf(
        leftShortcutRect?.top ?: height,
        rightShortcutRect?.top ?: height
    )
    val safeBottomPx = (shortcutRowTop - slotGap).coerceAtLeast(edgePadPx)
    val minY = if (unit > 0f) (edgePadPx - frameTop) / unit else 0f
    val maxY = if (unit > 0f) (safeBottomPx - frameTop) / unit else 0f
    val geometry = LocalClockGeometry.current
    val minYByState = remember(geometry, width, height, edgePadPx) {
        if (width <= 0f || height <= 0f) {
            emptyMap()
        } else {
            val largeFrame = geometry.frame(1f)
            val smallFrame = geometry.frame(0f)
            val largeUnit = width * largeFrame.width
            val smallUnit = width * smallFrame.width
            val largeTop = height * largeFrame.top
            val smallTop = height * smallFrame.top
            buildMap {
                if (largeUnit > 0f) {
                    val largeMin = (edgePadPx - largeTop) / largeUnit
                    put(ItemState.LARGE, largeMin)
                    put(ItemState.AOD_LARGE, largeMin)
                }
                if (smallUnit > 0f) {
                    val smallMin = (edgePadPx - smallTop) / smallUnit
                    put(ItemState.SMALL, smallMin)
                    put(ItemState.AOD_SMALL, smallMin)
                }
            }
        }
    }
    val maxYByState = remember(geometry, width, height, safeBottomPx) {
        if (width <= 0f || height <= 0f) {
            emptyMap()
        } else {
            val largeFrame = geometry.frame(1f)
            val smallFrame = geometry.frame(0f)
            val largeUnit = width * largeFrame.width
            val smallUnit = width * smallFrame.width
            val largeTop = height * largeFrame.top
            val smallTop = height * smallFrame.top
            buildMap {
                if (largeUnit > 0f) {
                    val largeMax = (safeBottomPx - largeTop) / largeUnit
                    put(ItemState.LARGE, largeMax)
                    put(ItemState.AOD_LARGE, largeMax)
                }
                if (smallUnit > 0f) {
                    val smallMax = (safeBottomPx - smallTop) / smallUnit
                    put(ItemState.SMALL, smallMax)
                    put(ItemState.AOD_SMALL, smallMax)
                }
            }
        }
    }
    LaunchedEffect(settled, itemBounds, minY, maxY, minYByState, maxYByState) {
        if (settled && itemBounds.isNotEmpty()) {
            onMeasured(itemBounds, minY, maxY, minYByState, maxYByState)
        }
    }

    val clockRaw = partitioned.clockRaw
    val gridRaw = partitioned.gridRaw
    val inlineRaw = partitioned.inlineRaw

    val clockRect = clockRaw?.padded(pad)
    val gridRect = gridRaw?.padded(pad)
    val inlineRect = inlineRaw?.padded(pad)

    val usedGridRows = remember(itemBounds, gridWidgetIds, gridRect, unit, pad) {
        val distinct = distinctRowCount(gridWidgetIds.mapNotNull { itemBounds[it] })
        val byHeight = if (gridRect != null && unit > 0f) {
            val contentH = ((gridRect.height() - pad * 2f) / unit).coerceAtLeast(0f)
            ((contentH + FaceGrid.GAP) / (FaceGrid.CELL + FaceGrid.GAP)).roundToInt().coerceAtLeast(1)
        } else 1
        maxOf(distinct, byHeight)
    }
    val usedInlineRows = remember(itemBounds, inlineWidgetIds) {
        distinctRowCount(inlineWidgetIds.mapNotNull { itemBounds[it] })
    }

    val displayGridRect = remember(
        gridRect,
        clockRect,
        inlineRect,
        activeTarget,
        composition.gridCols,
        composition.gridRows,
        usedGridRows,
        unit,
        frameLeft,
        pad,
        slotGap,
        edgePadPx,
        width,
        safeBottomPx
    ) {
        if (gridRect == null) null
        else {
            val frameMinX = if (unit > 0f) frameLeft + HORIZONTAL_EDGE * unit else edgePadPx
            val frameMaxX = if (unit > 0f) frameLeft + (1f - HORIZONTAL_EDGE) * unit else (width - edgePadPx)
            val hasFrameSpan = width > edgePadPx * 2f && frameMaxX > frameMinX + minTouch
            val screenMinX = if (hasFrameSpan) maxOf(edgePadPx, frameMinX) else edgePadPx
            val screenMaxX = if (hasFrameSpan) minOf(width - edgePadPx, frameMaxX).coerceAtLeast(screenMinX) else (width - edgePadPx).coerceAtLeast(screenMinX)

            if (activeTarget != LockTarget.WIDGET_GRID || unit <= 0f) {
                RectF(
                    gridRect.left.coerceIn(screenMinX, screenMaxX),
                    gridRect.top.coerceIn(edgePadPx, safeBottomPx),
                    gridRect.right.coerceIn(screenMinX, screenMaxX),
                    gridRect.bottom.coerceIn(edgePadPx, safeBottomPx)
                )
            } else {
                val targetCols = composition.gridCols.coerceIn(1, WidgetGrids.MAX_GRID_COLS)
                val targetRows = composition.gridRows.coerceIn(1, WidgetGrids.MAX_GRID_ROWS)
                val rowStepPx = unit * (FaceGrid.CELL + FaceGrid.GAP)
                val extraRows = (targetRows - usedGridRows).coerceAtLeast(0)
                val isAboveClock = clockRect != null && gridRect.centerY() < clockRect.centerY()

                var minAllowedTopPx = edgePadPx
                var maxAllowedBottomPx = safeBottomPx
                if (clockRect != null) {
                    if (isAboveClock) {
                        maxAllowedBottomPx = minOf(maxAllowedBottomPx, clockRect.top - slotGap)
                    } else {
                        minAllowedTopPx = maxOf(minAllowedTopPx, clockRect.bottom + slotGap)
                    }
                }
                if (inlineRect != null) {
                    if (inlineRect.centerY() < gridRect.centerY()) {
                        minAllowedTopPx = maxOf(minAllowedTopPx, inlineRect.bottom + slotGap)
                    } else {
                        maxAllowedBottomPx = minOf(maxAllowedBottomPx, inlineRect.top - slotGap)
                    }
                }

                val clampedTop = gridRect.top.coerceIn(edgePadPx, safeBottomPx)
                val rawMaxDisplayBottomPx = if (inlineRect != null && inlineRect.centerY() >= gridRect.centerY()) {
                    maxAllowedBottomPx
                } else {
                    maxOf(maxAllowedBottomPx, (shortcutRowTop - with(density) { 4.dp.toPx() }).coerceAtLeast(safeBottomPx))
                }
                val maxDisplayBottomPx = maxOf(clampedTop, rawMaxDisplayBottomPx)
                val clampedBottom = gridRect.bottom.coerceIn(clampedTop, maxDisplayBottomPx)
                val fullGridH = unit * FaceGrid.height(targetRows) + pad * 2f
                val rawTargetTop = if (isAboveClock) {
                    maxOf(minAllowedTopPx, minOf(clampedTop - extraRows * rowStepPx, clampedBottom - fullGridH)).coerceAtMost(clampedTop)
                } else {
                    clampedTop
                }
                val targetTop = rawTargetTop.coerceIn(edgePadPx, maxOf(edgePadPx, maxDisplayBottomPx))
                val rawTargetBottom = if (isAboveClock) {
                    clampedBottom
                } else {
                    minOf(maxDisplayBottomPx, maxOf(clampedBottom + extraRows * rowStepPx, clampedTop + fullGridH)).coerceAtLeast(clampedBottom)
                }
                val targetBottom = rawTargetBottom.coerceIn(targetTop, maxOf(targetTop, maxDisplayBottomPx))

                val targetW = unit * FaceGrid.width(targetCols) + pad * 2f
                val cx = (gridRect.left + gridRect.right) / 2f
                var leftLimit = screenMinX
                var rightLimit = screenMaxX
                listOfNotNull(clockRect, inlineRect).forEach { obs ->
                    val overlapsVertically = targetTop < obs.bottom + slotGap && targetBottom > obs.top - slotGap
                    if (overlapsVertically) {
                        if (obs.centerX() < cx) {
                            leftLimit = maxOf(leftLimit, obs.right + slotGap)
                        } else if (obs.centerX() > cx) {
                            rightLimit = minOf(rightLimit, obs.left - slotGap)
                        }
                    }
                }
                val effLeftLimit = minOf(leftLimit, gridRect.left).coerceIn(screenMinX, screenMaxX)
                val effRightLimit = maxOf(rightLimit, gridRect.right).coerceIn(effLeftLimit, screenMaxX)
                val clampedW = minOf(targetW, (effRightLimit - effLeftLimit).coerceAtLeast(1f))
                val desiredLeft = (cx - clampedW / 2f).coerceIn(
                    effLeftLimit,
                    (effRightLimit - clampedW).coerceAtLeast(effLeftLimit)
                )
                val desiredRight = (desiredLeft + clampedW).coerceAtMost(effRightLimit)
                val clampedGridLeft = gridRect.left.coerceIn(screenMinX, screenMaxX)
                val clampedGridRight = gridRect.right.coerceIn(clampedGridLeft, screenMaxX)
                RectF(
                    minOf(clampedGridLeft, desiredLeft).coerceIn(screenMinX, screenMaxX),
                    targetTop,
                    maxOf(clampedGridRight, desiredRight).coerceIn(screenMinX, screenMaxX),
                    targetBottom
                )
            }
        }
    }

    val displayInlineRect = remember(
        inlineRect,
        clockRect,
        gridRect,
        activeTarget,
        composition.inlineRows,
        usedInlineRows,
        unit,
        frameLeft,
        slotGap,
        edgePadPx,
        width,
        safeBottomPx
    ) {
        if (inlineRect == null) null
        else {
            val frameMinX = if (unit > 0f) frameLeft + HORIZONTAL_EDGE * unit else edgePadPx
            val frameMaxX = if (unit > 0f) frameLeft + (1f - HORIZONTAL_EDGE) * unit else (width - edgePadPx)
            val hasFrameSpan = width > edgePadPx * 2f && frameMaxX > frameMinX + minTouch
            val screenMinX = if (hasFrameSpan) maxOf(edgePadPx, frameMinX) else edgePadPx
            val screenMaxX = if (hasFrameSpan) minOf(width - edgePadPx, frameMaxX).coerceAtLeast(screenMinX) else (width - edgePadPx).coerceAtLeast(screenMinX)
            val clampedLeft = inlineRect.left.coerceIn(screenMinX, screenMaxX)
            val clampedRight = inlineRect.right.coerceIn(clampedLeft, screenMaxX)
            if (activeTarget != LockTarget.INLINE_GRID || unit <= 0f) {
                RectF(
                    clampedLeft,
                    inlineRect.top.coerceIn(edgePadPx, safeBottomPx),
                    clampedRight,
                    inlineRect.bottom.coerceIn(edgePadPx, safeBottomPx)
                )
            } else {
                val targetRows = composition.inlineRows.coerceIn(1, WidgetGrids.MAX_INLINE_ROWS)
                val rowStepPx = unit * (0.08f + FaceGrid.GAP)
                val extraRows = (targetRows - usedInlineRows).coerceAtLeast(0)
                val isAboveClock = clockRect != null && inlineRect.centerY() < clockRect.centerY()

                var minAllowedTopPx = edgePadPx
                var maxAllowedBottomPx = safeBottomPx
                if (clockRect != null) {
                    if (isAboveClock) {
                        maxAllowedBottomPx = minOf(maxAllowedBottomPx, clockRect.top - slotGap)
                    } else {
                        minAllowedTopPx = maxOf(minAllowedTopPx, clockRect.bottom + slotGap)
                    }
                }
                if (gridRect != null) {
                    if (gridRect.centerY() < inlineRect.centerY()) {
                        minAllowedTopPx = maxOf(minAllowedTopPx, gridRect.bottom + slotGap)
                    } else {
                        maxAllowedBottomPx = minOf(maxAllowedBottomPx, gridRect.top - slotGap)
                    }
                }

                val clampedTop = inlineRect.top.coerceIn(edgePadPx, safeBottomPx)
                val effectiveSafeBottom = maxOf(clampedTop, safeBottomPx)
                val clampedBottom = inlineRect.bottom.coerceIn(clampedTop, effectiveSafeBottom)
                val targetTop = if (isAboveClock) {
                    maxOf(minAllowedTopPx, clampedTop - extraRows * rowStepPx).coerceAtMost(clampedTop)
                } else {
                    clampedTop
                }.coerceIn(edgePadPx, effectiveSafeBottom)
                val effectiveMaxBottom = maxOf(clampedBottom, maxAllowedBottomPx)
                val targetBottom = if (isAboveClock) {
                    clampedBottom
                } else {
                    minOf(effectiveMaxBottom, clampedBottom + extraRows * rowStepPx).coerceAtLeast(clampedBottom)
                }.coerceIn(targetTop, maxOf(targetTop, effectiveSafeBottom))
                RectF(
                    clampedLeft,
                    targetTop,
                    clampedRight,
                    targetBottom
                )
            }
        }
    }

    val effectiveGridRect = displayGridRect ?: gridRect
    val effectiveInlineRect = displayInlineRect ?: inlineRect

    val detectedPlaceholdersAbove = remember(clockRect, effectiveGridRect, effectiveInlineRect, composition.widgetsAbove) {
        val ref = effectiveGridRect ?: effectiveInlineRect
        if (ref != null && clockRect != null) {
            ref.centerY() < clockRect.centerY()
        } else {
            composition.widgetsAbove
        }
    }

    val placeholders = remember(
        clockRect,
        effectiveGridRect,
        effectiveInlineRect,
        detectedPlaceholdersAbove,
        width,
        height,
        unit,
        frameLeft,
        edgePadPx,
        slotGap,
        safeBottomPx,
        gridSlotH,
        inlineSlotH,
        minTouch,
        isAod
    ) {
        WidgetGrids.calculatePlaceholders(
            clockRect = clockRect,
            gridRect = effectiveGridRect,
            inlineRect = effectiveInlineRect,
            widgetsAbove = detectedPlaceholdersAbove,
            width = width,
            height = height,
            unit = unit,
            frameLeft = frameLeft,
            edgePadPx = edgePadPx,
            slotGap = slotGap,
            safeBottomPx = safeBottomPx,
            gridSlotH = gridSlotH,
            inlineSlotH = inlineSlotH,
            minTouch = minTouch,
            isAod = isAod
        )
    }
    val gridPlaceholder = placeholders.gridPlaceholder
    val inlinePlaceholder = placeholders.inlinePlaceholder

    val interactiveRects = remember(clockRect, displayGridRect, gridPlaceholder, displayInlineRect, inlinePlaceholder) {
        buildMap {
            clockRect?.let { put(LockTarget.CLOCK, it) }
            (displayGridRect ?: gridPlaceholder)?.let { put(LockTarget.WIDGET_GRID, it) }
            (displayInlineRect ?: inlinePlaceholder)?.let { put(LockTarget.INLINE_GRID, it) }
        }
    }
    val resizableRects = remember(clockRect, displayGridRect, displayInlineRect) {
        buildMap {
            clockRect?.let { put(LockTarget.CLOCK, it) }
            displayGridRect?.let { put(LockTarget.WIDGET_GRID, it) }
            displayInlineRect?.let { put(LockTarget.INLINE_GRID, it) }
        }
    }
    val draggableRawRects = remember(clockRaw, gridRaw, inlineRaw, displayGridRect, displayInlineRect, activeTarget, pad) {
        buildMap {
            clockRaw?.let { put(LockTarget.CLOCK, it) }
            val activeGridRaw = if (activeTarget == LockTarget.WIDGET_GRID && displayGridRect != null) {
                displayGridRect.unpadded(pad)
            } else {
                gridRaw
            }
            activeGridRaw?.let { put(LockTarget.WIDGET_GRID, it) }
            val activeInlineRaw = if (activeTarget == LockTarget.INLINE_GRID && displayInlineRect != null) {
                displayInlineRect.unpadded(pad)
            } else {
                inlineRaw
            }
            activeInlineRaw?.let { put(LockTarget.INLINE_GRID, it) }
        }
    }
    val shortcutObstacleBounds = remember(leftShortcutRect, rightShortcutRect, pad, frameLeft, frameTop, unit) {
        if (unit <= 0f) emptyList()
        else listOfNotNull(leftShortcutRect, rightShortcutRect).map { rect ->
            rect.padded(pad).toBounds(frameLeft, frameTop, unit)
        }
    }

    var guides by remember { mutableStateOf(SnapResult()) }
    var activeDragging by remember { mutableStateOf(false) }
    var activeResizing by remember { mutableStateOf(false) }
    var activeResizeHandle by remember { mutableStateOf<ResizeHandle?>(null) }
    var liveGridDocked by remember(composition.gridDocked) { mutableStateOf(composition.gridDocked) }
    var liveInlineDocked by remember(composition.inlineDocked) { mutableStateOf(composition.inlineDocked) }

    LaunchedEffect(activeResizing, composition.gridCols, composition.gridRows, composition.inlineRows) {
        if (activeResizing) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val currentComposition by rememberUpdatedState(composition)
    val currentItemState by rememberUpdatedState(itemState)
    val currentTargets by rememberUpdatedState(interactiveRects)
    val currentResizables by rememberUpdatedState(resizableRects)
    val currentDraggables by rememberUpdatedState(draggableRawRects)
    val currentLeftShortcut by rememberUpdatedState(leftShortcutRect)
    val currentRightShortcut by rememberUpdatedState(rightShortcutRect)
    val currentShortcutObstacles by rememberUpdatedState(shortcutObstacleBounds)
    val currentIsAod by rememberUpdatedState(isAod)
    val currentClockAnalog by rememberUpdatedState(isClockAnalog)
    val currentClockPlacement by rememberUpdatedState(clockPlacement)
    val currentActive by rememberUpdatedState(activeTarget)
    val currentUnit by rememberUpdatedState(unit)
    val currentFrameLeft by rememberUpdatedState(frameLeft)
    val currentFrameTop by rememberUpdatedState(frameTop)
    val currentWidth by rememberUpdatedState(width)
    val currentHeight by rememberUpdatedState(height)
    val currentSafeBottom by rememberUpdatedState(safeBottomPx)
    val currentSelect by rememberUpdatedState(onSelectTarget)
    val currentGestureStart by rememberUpdatedState(onGestureStart)
    val currentDrag by rememberUpdatedState(onDrag)
    val currentClockTransform by rememberUpdatedState(onClockTransform)
    val currentGridSizeChange by rememberUpdatedState(onGridSizeChange)
    val currentInlineRowsChange by rememberUpdatedState(onInlineRowsChange)
    val currentDragEnd by rememberUpdatedState(onDragEnd)
    val currentToggleWidgetsPosition by rememberUpdatedState(onToggleWidgetsPosition)
    val currentItemBounds by rememberUpdatedState(itemBounds)
    val currentGridWidgetIds by rememberUpdatedState(gridWidgetIds)
    val currentSelectWidgetItem by rememberUpdatedState(onSelectWidgetItem)

    fun hitAt(position: Offset): Pair<LockTarget, ShortcutSlot?>? {
        if (!currentIsAod) {
            if (currentLeftShortcut?.containsWithSlop(position, pad * 1.5f) == true) {
                return LockTarget.SHORTCUTS to ShortcutSlot.LEFT
            }
            if (currentRightShortcut?.containsWithSlop(position, pad * 1.5f) == true) {
                return LockTarget.SHORTCUTS to ShortcutSlot.RIGHT
            }
        }
        return currentTargets.entries
            .filter { (_, rect) -> rect.containsWithSlop(position, pad) }
            .minByOrNull { (_, rect) -> rect.width() * rect.height() }
            ?.key
            ?.let { it to null }
    }

    fun hitResizeHandle(position: Offset): Pair<LockTarget, ResizeHandle>? {
        val selected = currentActive ?: return null
        val rect = currentResizables[selected] ?: return null
        val allowCorners = selected == LockTarget.CLOCK || selected == LockTarget.WIDGET_GRID
        val allowHorizontal = (selected == LockTarget.CLOCK && !currentClockAnalog) || selected == LockTarget.WIDGET_GRID
        val allowVertical = (selected == LockTarget.CLOCK && !currentClockAnalog) || selected == LockTarget.WIDGET_GRID || selected == LockTarget.INLINE_GRID

        val innerX = minOf(handleInnerPx, rect.width() * 0.25f)
        val innerY = minOf(handleInnerPx, rect.height() * 0.25f)

        if (allowCorners) {
            val inLeft = position.x in (rect.left - handleOuterPx)..(rect.left + innerX)
            val inRight = position.x in (rect.right - innerX)..(rect.right + handleOuterPx)
            val inTop = position.y in (rect.top - handleOuterPx)..(rect.top + innerY)
            val inBottom = position.y in (rect.bottom - innerY)..(rect.bottom + handleOuterPx)
            when {
                inLeft && inTop -> return selected to ResizeHandle.TOP_LEFT
                inRight && inTop -> return selected to ResizeHandle.TOP_RIGHT
                inLeft && inBottom -> return selected to ResizeHandle.BOTTOM_LEFT
                inRight && inBottom -> return selected to ResizeHandle.BOTTOM_RIGHT
            }
        }

        val cx = (rect.left + rect.right) / 2f
        val cy = (rect.top + rect.bottom) / 2f
        val halfH = minOf(pillHalfSpanPx, rect.width() * 0.28f).coerceAtLeast(handleInnerPx)
        val halfV = minOf(pillHalfSpanPx, rect.height() * 0.28f).coerceAtLeast(handleInnerPx)
        val edgeInnerX = minOf(handleInnerPx * 0.85f, rect.width() * 0.22f)
        val edgeInnerY = minOf(handleInnerPx * 0.85f, rect.height() * 0.22f)

        if (allowVertical) {
            if (position.x in (cx - halfH)..(cx + halfH)) {
                if (position.y in (rect.top - handleOuterPx)..(rect.top + edgeInnerY)) {
                    return selected to ResizeHandle.TOP
                }
                if (position.y in (rect.bottom - edgeInnerY)..(rect.bottom + handleOuterPx)) {
                    return selected to ResizeHandle.BOTTOM
                }
            }
        }
        if (allowHorizontal) {
            if (position.y in (cy - halfV)..(cy + halfV)) {
                if (position.x in (rect.left - handleOuterPx)..(rect.left + edgeInnerX)) {
                    return selected to ResizeHandle.LEFT
                }
                if (position.x in (rect.right - edgeInnerX)..(rect.right + handleOuterPx)) {
                    return selected to ResizeHandle.RIGHT
                }
            }
        }
        return null
    }

    var overlayCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun PointerInputChange.screenPosition(): Offset {
        val coords = overlayCoords
        return if (coords != null && coords.isAttached) coords.localToRoot(position) else position
    }

    fun currentOverlayScale(): Float {
        val coords = overlayCoords?.takeIf { it.isAttached } ?: return 1f
        val p0 = coords.localToRoot(Offset.Zero)
        val p1 = coords.localToRoot(Offset(100f, 0f))
        return ((p1.x - p0.x) / 100f).takeIf { it.isFinite() && it > 0.05f } ?: 1f
    }

    Box(
        Modifier
            .matchParentSize()
            .onGloballyPositioned { overlayCoords = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val resizeHit = hitResizeHandle(down.position)
                    val hitPair = if (resizeHit != null) resizeHit.first to null else hitAt(down.position)
                    val hit = hitPair?.first
                    val hitSlot = hitPair?.second
                    val unitAtDown = currentUnit
                    val frameLeftAtDown = currentFrameLeft
                    val frameTopAtDown = currentFrameTop
                    val rawStart = hit?.let { currentDraggables[it] }?.let(::RectF)
                    val resizeStartRect = resizeHit?.first?.let { currentResizables[it] }?.let(::RectF)
                    val resizeStartRawRect = resizeHit?.first?.let { currentDraggables[it] }?.let(::RectF)
                    val startBoundsByGroup = if (hit != null && hit != LockTarget.SHORTCUTS && unitAtDown > 0f) {
                        currentDraggables.mapValues { (_, rect) ->
                            rect.toBounds(frameLeftAtDown, frameTopAtDown, unitAtDown)
                        }
                    } else emptyMap()
                    val startBounds = startBoundsByGroup[hit]

                    val clockItemAtDown = currentComposition.clockItem
                    val stateAtDown = currentItemState
                    val startClockPlacement = currentClockPlacement
                    val startClockScale = (clockItemAtDown?.scale(stateAtDown) ?: 1f).coerceAtLeast(0.05f)
                    val startClockWidthStretch = if (currentClockAnalog) {
                        1f
                    } else {
                        (clockItemAtDown?.widthStretch(stateAtDown) ?: 1f).coerceAtLeast(0.05f)
                    }
                    val startClockHeightStretch = if (currentClockAnalog) {
                        1f
                    } else {
                        (clockItemAtDown?.heightStretch(stateAtDown) ?: 1f).coerceAtLeast(0.05f)
                    }
                    val resizeObstaclesPx = if (resizeHit?.first == LockTarget.CLOCK) {
                        listOfNotNull(
                            currentDraggables[LockTarget.WIDGET_GRID],
                            currentDraggables[LockTarget.INLINE_GRID],
                            if (!currentIsAod) currentLeftShortcut else null,
                            if (!currentIsAod) currentRightShortcut else null
                        ).map { it.padded(slotGap) }
                    } else {
                        emptyList()
                    }
                    val startGridCols = currentComposition.gridCols
                    val startGridRows = currentComposition.gridRows
                    val startInlineRows = currentComposition.inlineRows
                    var lastSentGridSize = startGridCols to startGridRows
                    var lastSentInlineRows = startInlineRows
                    var lastSentClockScale = Float.NaN
                    var lastSentClockWStretch = Float.NaN
                    var lastSentClockHStretch = Float.NaN
                    var lastSentClockPlacement: FacePlacement? = null

                    liveGridDocked = currentComposition.gridDocked
                    liveInlineDocked = currentComposition.inlineDocked

                    var activePointerId = down.id
                    var prevScreenPos = down.screenPosition()
                    var totalPx = Offset.Zero
                    var appliedDeltas = startBoundsByGroup.keys.associateWith { 0f to 0f }
                    var movedBeyondSlop = false
                    var dragging = false
                    var resizing = false
                    var finishedCleanly = false
                    val slop = viewConfiguration.touchSlop

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            val change = pressed.firstOrNull { it.id == activePointerId } ?: pressed.first()
                            val currScreenPos = change.screenPosition()
                            if (change.id != activePointerId) {
                                activePointerId = change.id
                                prevScreenPos = currScreenPos
                            } else {
                                val stepScreen = currScreenPos - prevScreenPos
                                prevScreenPos = currScreenPos
                                totalPx += stepScreen / currentOverlayScale()
                            }
                            if (!movedBeyondSlop && totalPx.getDistance() > slop) {
                                movedBeyondSlop = true
                                if (resizeHit != null && resizeStartRect != null) {
                                    resizing = true
                                    activeResizing = true
                                    activeResizeHandle = resizeHit.second
                                    currentGestureStart(resizeHit.first)
                                } else if (hit != null && hit != LockTarget.SHORTCUTS && startBounds != null) {
                                    dragging = true
                                    activeDragging = true
                                    currentGestureStart(hit)
                                }
                            }

                        if (resizing && resizeHit != null && resizeStartRect != null) {
                            change.consume()
                            val u = currentUnit.takeIf { it > 0f } ?: continue
                            val handle = resizeHit.second
                            val startW = resizeStartRect.width().coerceAtLeast(minTouch)
                            val startH = resizeStartRect.height().coerceAtLeast(minTouch)
                            val sx = when (handle) {
                                ResizeHandle.TOP_RIGHT, ResizeHandle.BOTTOM_RIGHT, ResizeHandle.RIGHT -> 1f
                                ResizeHandle.TOP_LEFT, ResizeHandle.BOTTOM_LEFT, ResizeHandle.LEFT -> -1f
                                ResizeHandle.TOP, ResizeHandle.BOTTOM -> 0f
                            }
                            val sy = when (handle) {
                                ResizeHandle.BOTTOM_LEFT, ResizeHandle.BOTTOM_RIGHT, ResizeHandle.BOTTOM -> 1f
                                ResizeHandle.TOP_LEFT, ResizeHandle.TOP_RIGHT, ResizeHandle.TOP -> -1f
                                ResizeHandle.LEFT, ResizeHandle.RIGHT -> 0f
                            }

                            when (resizeHit.first) {
                                LockTarget.CLOCK -> {
                                    val startRaw = resizeStartRawRect ?: resizeStartRect
                                    val rawW = startRaw.width().coerceAtLeast(minTouch)
                                    val rawH = startRaw.height().coerceAtLeast(minTouch)
                                    val frameMinLeftPx = currentFrameLeft + HORIZONTAL_EDGE * u
                                    val frameMaxRightPx = currentFrameLeft + (1f - HORIZONTAL_EDGE) * u
                                    val hasFrameSpan = currentWidth > edgePadPx * 2f && frameMaxRightPx > frameMinLeftPx + minTouch
                                    val minLeftPx = if (hasFrameSpan) maxOf(edgePadPx, frameMinLeftPx) else edgePadPx
                                    val maxRightPx = (if (hasFrameSpan) minOf(currentWidth - edgePadPx, frameMaxRightPx) else (currentWidth - edgePadPx))
                                        .coerceAtLeast(minLeftPx + minTouch)
                                    val minTopPx = edgePadPx
                                    val maxBottomPx = currentSafeBottom.coerceAtLeast(minTopPx + minTouch)
                                    val hardMaxW = when {
                                        sx > 0f -> maxRightPx - startRaw.left
                                        sx < 0f -> startRaw.right - minLeftPx
                                        else -> rawW
                                    }.coerceAtLeast(minTouch)
                                    val hardMaxH = when {
                                        sy > 0f -> maxBottomPx - startRaw.top
                                        sy < 0f -> startRaw.bottom - minTopPx
                                        else -> rawH
                                    }.coerceAtLeast(minTouch)
                                    val growthLimitW = maxOf(1f, hardMaxW / rawW)
                                    val growthLimitH = maxOf(1f, hardMaxH / rawH)

                                    fun placedFor(left: Float, right: Float, top: Float): FacePlacement {
                                        val nextX = when (startClockPlacement.anchor) {
                                            FaceAlign.START -> startClockPlacement.x + (left - startRaw.left) / u
                                            FaceAlign.CENTER -> startClockPlacement.x + ((left + right) * 0.5f - startRaw.centerX()) / u
                                            FaceAlign.END -> startClockPlacement.x + (right - startRaw.right) / u
                                        }
                                        val nextY = startClockPlacement.y + (top - startRaw.top) / u
                                        return startClockPlacement.copy(x = nextX, y = nextY)
                                    }

                                    fun emitClockTransformIfChanged(
                                        nextScale: Float,
                                        nextWStretch: Float,
                                        nextHStretch: Float,
                                        nextPlacement: FacePlacement
                                    ) {
                                        val prevP = lastSentClockPlacement
                                        val placementChanged = prevP == null ||
                                            prevP.anchor != nextPlacement.anchor ||
                                            abs(prevP.x - nextPlacement.x) > 0.001f ||
                                            abs(prevP.y - nextPlacement.y) > 0.001f
                                        val transformChanged = lastSentClockScale.isNaN() ||
                                            abs(lastSentClockScale - nextScale) > 0.002f ||
                                            abs(lastSentClockWStretch - nextWStretch) > 0.002f ||
                                            abs(lastSentClockHStretch - nextHStretch) > 0.002f
                                        if (placementChanged || transformChanged) {
                                            lastSentClockScale = nextScale
                                            lastSentClockWStretch = nextWStretch
                                            lastSentClockHStretch = nextHStretch
                                            lastSentClockPlacement = nextPlacement
                                            currentClockTransform(
                                                currentItemState,
                                                nextScale,
                                                nextWStretch,
                                                nextHStretch,
                                                nextPlacement
                                            )
                                        }
                                    }

                                    when (handle) {
                                        ResizeHandle.TOP_LEFT,
                                        ResizeHandle.TOP_RIGHT,
                                        ResizeHandle.BOTTOM_LEFT,
                                        ResizeHandle.BOTTOM_RIGHT -> {
                                            val rx = (rawW + sx * totalPx.x) / rawW
                                            val ry = (rawH + sy * totalPx.y) / rawH
                                            val rawFactor = (rx + ry) * 0.5f
                                            val maxFactor = minOf(MAX_CLOCK_SCALE / startClockScale, growthLimitW, growthLimitH)
                                            val minFactor = maxOf(MIN_CLOCK_SCALE / startClockScale, minTouch / minOf(rawW, rawH))
                                            val factor = maxNonOverlappingFactor(
                                                desiredFactor = rawFactor,
                                                minFactorBound = minFactor,
                                                maxFactorBound = maxFactor,
                                                startRaw = startRaw,
                                                obstacles = resizeObstaclesPx
                                            ) { f ->
                                                val w = rawW * f
                                                val h = rawH * f
                                                val l = if (sx > 0f) startRaw.left else startRaw.right - w
                                                val t = if (sy > 0f) startRaw.top else startRaw.bottom - h
                                                RectF(l, t, l + w, t + h)
                                            }
                                            val nextScale = (startClockScale * factor).coerceIn(MIN_CLOCK_SCALE, MAX_CLOCK_SCALE)
                                            val actualFactor = (nextScale / startClockScale).coerceAtLeast(0.01f)
                                            val actualW = rawW * actualFactor
                                            val actualH = rawH * actualFactor
                                            val actualLeft = if (sx > 0f) startRaw.left else startRaw.right - actualW
                                            val actualTop = if (sy > 0f) startRaw.top else startRaw.bottom - actualH
                                            emitClockTransformIfChanged(
                                                nextScale = nextScale,
                                                nextWStretch = startClockWidthStretch,
                                                nextHStretch = startClockHeightStretch,
                                                nextPlacement = placedFor(actualLeft, actualLeft + actualW, actualTop)
                                            )
                                        }

                                        ResizeHandle.LEFT, ResizeHandle.RIGHT -> if (!currentClockAnalog) {
                                            val rawFactor = (rawW + sx * totalPx.x) / rawW
                                            val maxFactor = minOf(MAX_CLOCK_STRETCH / startClockWidthStretch, growthLimitW)
                                            val minFactor = maxOf(MIN_CLOCK_STRETCH / startClockWidthStretch, minTouch / rawW)
                                            val factor = maxNonOverlappingFactor(
                                                desiredFactor = rawFactor,
                                                minFactorBound = minFactor,
                                                maxFactorBound = maxFactor,
                                                startRaw = startRaw,
                                                obstacles = resizeObstaclesPx
                                            ) { f ->
                                                val w = rawW * f
                                                val l = if (sx > 0f) startRaw.left else startRaw.right - w
                                                RectF(l, startRaw.top, l + w, startRaw.bottom)
                                            }
                                            val nextWidthStretch = (startClockWidthStretch * factor).coerceIn(MIN_CLOCK_STRETCH, MAX_CLOCK_STRETCH)
                                            val actualFactor = (nextWidthStretch / startClockWidthStretch).coerceAtLeast(0.01f)
                                            val actualW = rawW * actualFactor
                                            val actualLeft = if (sx > 0f) startRaw.left else startRaw.right - actualW
                                            emitClockTransformIfChanged(
                                                nextScale = startClockScale,
                                                nextWStretch = nextWidthStretch,
                                                nextHStretch = startClockHeightStretch,
                                                nextPlacement = placedFor(actualLeft, actualLeft + actualW, startRaw.top)
                                            )
                                        }

                                        ResizeHandle.TOP, ResizeHandle.BOTTOM -> if (!currentClockAnalog) {
                                            val rawFactor = (rawH + sy * totalPx.y) / rawH
                                            val maxFactor = minOf(MAX_CLOCK_STRETCH / startClockHeightStretch, growthLimitH)
                                            val minFactor = maxOf(MIN_CLOCK_STRETCH / startClockHeightStretch, minTouch / rawH)
                                            val factor = maxNonOverlappingFactor(
                                                desiredFactor = rawFactor,
                                                minFactorBound = minFactor,
                                                maxFactorBound = maxFactor,
                                                startRaw = startRaw,
                                                obstacles = resizeObstaclesPx
                                            ) { f ->
                                                val h = rawH * f
                                                val t = if (sy > 0f) startRaw.top else startRaw.bottom - h
                                                RectF(startRaw.left, t, startRaw.right, t + h)
                                            }
                                            val nextHeightStretch = (startClockHeightStretch * factor).coerceIn(MIN_CLOCK_STRETCH, MAX_CLOCK_STRETCH)
                                            val actualFactor = (nextHeightStretch / startClockHeightStretch).coerceAtLeast(0.01f)
                                            val actualH = rawH * actualFactor
                                            val actualTop = if (sy > 0f) startRaw.top else startRaw.bottom - actualH
                                            emitClockTransformIfChanged(
                                                nextScale = startClockScale,
                                                nextWStretch = startClockWidthStretch,
                                                nextHStretch = nextHeightStretch,
                                                nextPlacement = placedFor(startRaw.left, startRaw.right, actualTop)
                                            )
                                        }
                                    }
                                }

                                LockTarget.WIDGET_GRID -> {
                                    val cellStepPx = (u * (FaceGrid.CELL + FaceGrid.GAP)).coerceAtLeast(minTouch * 0.6f)
                                    val deltaCols = if (sx != 0f) (sx * totalPx.x * 2f / cellStepPx).roundToInt() else 0
                                    val deltaRows = if (sy != 0f) (sy * totalPx.y / cellStepPx).roundToInt() else 0
                                    val nextCols = (startGridCols + deltaCols).coerceIn(1, WidgetGrids.MAX_GRID_COLS)
                                    val nextRows = (startGridRows + deltaRows).coerceIn(1, WidgetGrids.MAX_GRID_ROWS)
                                    val targetSize = nextCols to nextRows
                                    if (targetSize != lastSentGridSize) {
                                        lastSentGridSize = targetSize
                                        currentGridSizeChange(currentItemState, nextCols, nextRows)
                                    }
                                }

                                LockTarget.INLINE_GRID -> {
                                    val rowStepPx = (u * (0.08f + FaceGrid.GAP)).coerceAtLeast(minTouch * 0.55f)
                                    val deltaRows = if (sy != 0f) (sy * totalPx.y / rowStepPx).roundToInt() else 0
                                    val nextRows = (startInlineRows + deltaRows).coerceIn(1, WidgetGrids.MAX_INLINE_ROWS)
                                    if (nextRows != lastSentInlineRows) {
                                        lastSentInlineRows = nextRows
                                        currentInlineRowsChange(currentItemState, nextRows)
                                    }
                                }

                                LockTarget.SHORTCUTS -> Unit
                            }
                            continue
                        }

                        if (!dragging || hit == null || rawStart == null || startBounds == null) continue
                        val u = currentUnit.takeIf { it > 0f } ?: continue
                        change.consume()

                        val fLeft = currentFrameLeft
                        val fTop = currentFrameTop
                        val movingBounds = rawStart.toBounds(fLeft - totalPx.x, fTop - totalPx.y, u)
                        val liveOtherBounds = startBoundsByGroup.entries
                            .filter { it.key != hit }
                            .map { (key, bounds) ->
                                val (dx, dy) = appliedDeltas[key] ?: (0f to 0f)
                                ItemBounds(bounds.left + dx, bounds.top + dy, bounds.right + dx, bounds.bottom + dy)
                            }
                        val screenCenterY = (currentHeight / 2f - fTop) / u
                        val snapResult = ItemSnapper.snap(movingBounds, liveOtherBounds, screenCenterY, snapYToOthers = false)

                        val newX = snapResult.guideX != null && snapResult.guideX != guides.guideX
                        val newY = snapResult.guideY != null && snapResult.guideY != guides.guideY
                        if (newX || newY) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        guides = snapResult

                        val rawDx = totalPx.x / u + snapResult.dx
                        val rawDy = totalPx.y / u + snapResult.dy
                        val minY = (edgePadPx - fTop) / u
                        val maxYBound = (currentSafeBottom - fTop) / u
                        val stickyResult = WidgetGrids.solveStickyDrag(
                            activeTarget = hit,
                            startBounds = startBoundsByGroup,
                            rawDx = rawDx,
                            rawDy = rawDy,
                            lastValidDeltas = appliedDeltas,
                            gridDocked = liveGridDocked,
                            inlineDocked = liveInlineDocked,
                            minX = HORIZONTAL_EDGE,
                            maxX = 1f - HORIZONTAL_EDGE,
                            minY = minY,
                            maxY = maxYBound,
                            fixedObstacles = currentShortcutObstacles
                        )
                        if (stickyResult.attachedEvent) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        val prevGridDocked = liveGridDocked
                        val prevInlineDocked = liveInlineDocked
                        liveGridDocked = stickyResult.gridDocked
                        liveInlineDocked = stickyResult.inlineDocked

                        val steps = buildMap {
                            stickyResult.deltas.forEach { (key, next) ->
                                val prev = appliedDeltas[key] ?: (0f to 0f)
                                val stepX = next.first - prev.first
                                val stepY = next.second - prev.second
                                if (abs(stepX) > 1e-6f || abs(stepY) > 1e-6f) {
                                    put(key, stepX to stepY)
                                }
                            }
                        }
                            val dockedChanged = liveGridDocked != prevGridDocked || liveInlineDocked != prevInlineDocked
                            appliedDeltas = stickyResult.deltas
                            if (steps.isNotEmpty() || dockedChanged) {
                                currentDrag(steps, liveGridDocked, liveInlineDocked)
                            }
                        }
                        finishedCleanly = true
                    } finally {
                        if (!finishedCleanly && (resizing || dragging)) {
                            activeResizing = false
                            activeResizeHandle = null
                            activeDragging = false
                            currentDragEnd()
                        }
                    }

                    guides = SnapResult()
                    if (resizing || dragging) {
                        activeResizing = false
                        activeResizeHandle = null
                        activeDragging = false
                        currentDragEnd()
                    } else if (!movedBeyondSlop) {
                        currentSelect(hit, hitSlot, hit != null)
                        if (hit == LockTarget.WIDGET_GRID && unitAtDown > 0f) {
                            val fx = (down.position.x - frameLeftAtDown) / unitAtDown
                            val fy = (down.position.y - frameTopAtDown) / unitAtDown
                            val tappedWidgetId = currentGridWidgetIds.firstOrNull { id ->
                                currentItemBounds[id]?.let { b ->
                                    fx in (b.left - 0.01f)..(b.right + 0.01f) &&
                                        fy in (b.top - 0.01f)..(b.bottom + 0.01f)
                                } == true
                            }
                            if (tappedWidgetId != null) {
                                currentSelectWidgetItem(tappedWidgetId)
                            }
                        }
                    }
                }
            }
    )

    gridPlaceholder?.let { rect ->
        EmptySlotPill(
            rect = rect,
            label = stringResource(R.string.slot_add_widgets),
            selected = activeTarget == LockTarget.WIDGET_GRID,
            tag = "lock_slot_widgets"
        )
    }

    inlinePlaceholder?.let { rect ->
        EmptySlotPill(
            rect = rect,
            label = stringResource(R.string.slot_add_inline),
            selected = activeTarget == LockTarget.INLINE_GRID,
            tag = "lock_slot_inline"
        )
    }

    if (!isAod) {
        leftShortcutRect?.let { rect ->
            LockscreenShortcutOrb(
                rect = rect,
                shortcut = shortcutLeft,
                slotLabel = stringResource(R.string.shortcut_slot_left),
                selected = activeTarget == LockTarget.SHORTCUTS && activeShortcutSlot == ShortcutSlot.LEFT,
                tag = "lock_shortcut_left"
            )
        }
        rightShortcutRect?.let { rect ->
            LockscreenShortcutOrb(
                rect = rect,
                shortcut = shortcutRight,
                slotLabel = stringResource(R.string.shortcut_slot_right),
                selected = activeTarget == LockTarget.SHORTCUTS && activeShortcutSlot == ShortcutSlot.RIGHT,
                tag = "lock_shortcut_right"
            )
        }
    }

    clockRect?.let { rect ->
        val isSelected = activeTarget == LockTarget.CLOCK
        SelectionZoneFrame(
            rect = rect,
            selected = isSelected,
            dragging = activeDragging && isSelected,
            columns = 1,
            rows = 1,
            allowCorners = true,
            allowHorizontalEdges = !isClockAnalog,
            allowVerticalEdges = !isClockAnalog,
            activeHandle = if (isSelected && activeResizing) activeResizeHandle else null,
            animate = !activeDragging && !activeResizing
        )
    }

    displayGridRect?.let { rect ->
        val isSelected = activeTarget == LockTarget.WIDGET_GRID
        SelectionZoneFrame(
            rect = rect,
            selected = isSelected,
            dragging = activeDragging && isSelected,
            columns = composition.gridCols.coerceIn(1, WidgetGrids.MAX_GRID_COLS),
            rows = composition.gridRows.coerceIn(1, WidgetGrids.MAX_GRID_ROWS),
            allowCorners = true,
            allowHorizontalEdges = true,
            allowVerticalEdges = true,
            activeHandle = if (isSelected && activeResizing) activeResizeHandle else null,
            animate = !activeDragging && !activeResizing,
            cellPadPx = pad,
            colCellRatio = FaceGrid.CELL,
            colGapRatio = FaceGrid.GAP,
            rowCellRatio = FaceGrid.CELL,
            rowGapRatio = FaceGrid.GAP
        )
    }

    displayInlineRect?.let { rect ->
        val isSelected = activeTarget == LockTarget.INLINE_GRID
        SelectionZoneFrame(
            rect = rect,
            selected = isSelected,
            dragging = activeDragging && isSelected,
            columns = 1,
            rows = composition.inlineRows.coerceIn(1, WidgetGrids.MAX_INLINE_ROWS),
            allowCorners = false,
            allowHorizontalEdges = false,
            allowVerticalEdges = true,
            activeHandle = if (isSelected && activeResizing) activeResizeHandle else null,
            animate = !activeDragging && !activeResizing,
            cellPadPx = pad,
            rowCellRatio = 0.08f,
            rowGapRatio = FaceGrid.GAP
        )
    }

    val bottomMostWidgetRect = remember(displayGridRect, gridPlaceholder, displayInlineRect, inlinePlaceholder) {
        listOfNotNull(displayGridRect ?: gridPlaceholder, displayInlineRect ?: inlinePlaceholder)
            .maxByOrNull { it.bottom }
    }
    val topMostWidgetRect = remember(displayGridRect, gridPlaceholder, displayInlineRect, inlinePlaceholder) {
        listOfNotNull(displayGridRect ?: gridPlaceholder, displayInlineRect ?: inlinePlaceholder)
            .minByOrNull { it.top }
    }

    val widgetSelected = activeTarget == LockTarget.WIDGET_GRID || activeTarget == LockTarget.INLINE_GRID
    if (widgetSelected && bottomMostWidgetRect != null && topMostWidgetRect != null && !activeDragging && !activeResizing && unit > 0f) {
        val buttonSize = 34.dp
        val buttonPx = with(density) { buttonSize.toPx() }
        val btnRadius = buttonPx / 2f
        val btnGap = with(density) { 8.dp.toPx() }
        val activeWidgetRect = when (activeTarget) {
            LockTarget.WIDGET_GRID -> displayGridRect ?: gridPlaceholder ?: bottomMostWidgetRect
            LockTarget.INLINE_GRID -> displayInlineRect ?: inlinePlaceholder ?: bottomMostWidgetRect
        }
        val activeRealRect = when (activeTarget) {
            LockTarget.WIDGET_GRID -> displayGridRect
            LockTarget.INLINE_GRID -> displayInlineRect
        }
        val referenceRect = activeRealRect ?: displayGridRect ?: displayInlineRect ?: activeWidgetRect
        val actuallyWidgetsAbove = if (clockRect != null) {
            referenceRect.centerY() < clockRect.centerY()
        } else {
            composition.widgetsAbove
        }
        val minBtnX = edgePadPx + btnRadius
        val maxBtnX = (width - edgePadPx - btnRadius).coerceAtLeast(minBtnX)
        val cx = ((activeWidgetRect.left + activeWidgetRect.right) / 2f).coerceIn(minBtnX, maxBtnX)
        val minBtnY = edgePadPx + btnRadius
        val maxBtnY = (height - edgePadPx - btnRadius).coerceAtLeast(minBtnY)

        val aboveBlockBottom = if (clockRect != null) {
            listOfNotNull(displayGridRect ?: gridPlaceholder, displayInlineRect ?: inlinePlaceholder)
                .filter { it.centerY() < clockRect.centerY() }
                .maxOfOrNull { it.bottom }
        } else {
            null
        }
        val shortcutToggleGap = btnGap * 0.5f
        val toggleObstacles = listOfNotNull(
            clockRect,
            displayGridRect,
            displayInlineRect,
            gridPlaceholder,
            inlinePlaceholder,
            if (!isAod) leftShortcutRect?.padded(shortcutToggleGap) else null,
            if (!isAod) rightShortcutRect?.padded(shortcutToggleGap) else null
        )
        val candidatePositions = buildList {
            if (actuallyWidgetsAbove) {
                if (clockRect != null && clockRect.top > activeWidgetRect.bottom) {
                    add(Offset(cx, (activeWidgetRect.bottom + clockRect.top) / 2f))
                }
                if (clockRect != null && aboveBlockBottom != null && clockRect.top > aboveBlockBottom) {
                    add(Offset(cx, (aboveBlockBottom + clockRect.top) / 2f))
                }
                add(Offset(cx, activeWidgetRect.bottom + btnGap + btnRadius))
                add(Offset(cx, activeWidgetRect.top - btnGap - btnRadius))
                add(Offset(cx, topMostWidgetRect.top - btnGap - btnRadius))
                if (clockRect != null) {
                    add(Offset(cx, clockRect.bottom + btnGap + btnRadius))
                }
            } else {
                add(Offset(cx, activeWidgetRect.bottom + btnGap + btnRadius))
                add(Offset(cx, bottomMostWidgetRect.bottom + btnGap + btnRadius))
                if (clockRect != null && activeWidgetRect.top > clockRect.bottom) {
                    add(Offset(cx, (clockRect.bottom + activeWidgetRect.top) / 2f))
                }
                if (clockRect != null && topMostWidgetRect.top > clockRect.bottom) {
                    add(Offset(cx, (clockRect.bottom + topMostWidgetRect.top) / 2f))
                }
                add(Offset(cx, activeWidgetRect.top - btnGap - btnRadius))
                add(Offset(cx, topMostWidgetRect.top - btnGap - btnRadius))
                if (clockRect != null) {
                    add(Offset(cx, clockRect.top - btnGap - btnRadius))
                }
            }
            val sideY = activeWidgetRect.centerY().coerceIn(minBtnY, maxBtnY)
            add(Offset(activeWidgetRect.left - btnGap - btnRadius, sideY))
            add(Offset(activeWidgetRect.right + btnGap + btnRadius, sideY))
        }
        fun btnOverlapArea(pos: Offset): Float {
            val bRect = RectF(pos.x - btnRadius, pos.y - btnRadius, pos.x + btnRadius, pos.y + btnRadius)
            return toggleObstacles.sumOf { obs -> rectOverlapArea(bRect, obs).toDouble() }.toFloat()
        }
        val validPos = candidatePositions.firstOrNull { pos ->
            pos.x in minBtnX..maxBtnX &&
                pos.y in minBtnY..maxBtnY &&
                toggleObstacles.none { obs ->
                    pos.x + btnRadius > obs.left + 1f &&
                        pos.x - btnRadius < obs.right - 1f &&
                        pos.y + btnRadius > obs.top + 1f &&
                        pos.y - btnRadius < obs.bottom - 1f
                }
        }
        val bestFallback = validPos ?: candidatePositions
            .map { pos -> Offset(pos.x.coerceIn(minBtnX, maxBtnX), pos.y.coerceIn(minBtnY, maxBtnY)) }
            .minByOrNull(::btnOverlapArea)
            ?: Offset(cx, (activeWidgetRect.bottom + btnGap + btnRadius).coerceIn(minBtnY, maxBtnY))

        GridPositionToggleButton(
            widgetsAbove = actuallyWidgetsAbove,
            centerX = bestFallback.x,
            centerY = bestFallback.y,
            onToggle = currentToggleWidgetsPosition
        )
    }

    if (activeDragging && unit > 0f && (guides.guideX != null || guides.guideY != null)) {
        val screenCenterY = (height / 2f - frameTop) / unit
        SmartCenterGuides(
            guides = guides,
            frameLeft = frameLeft,
            frameTop = frameTop,
            unit = unit,
            screenCenterY = screenCenterY
        )
    }
}

@Composable
private fun LockscreenShortcutOrb(
    rect: RectF,
    shortcut: LockscreenAffordance,
    slotLabel: String,
    selected: Boolean,
    tag: String
) {
    val density = LocalDensity.current
    val isEmpty = shortcut.isNone
    val shortcutName = affordanceLabel(shortcut)
    val fillColor by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            isEmpty -> Color.Black.copy(alpha = 0.28f)
            else -> Color(0xFF1F2227).copy(alpha = 0.78f)
        },
        tween(200),
        label = "shortcutOrbFill"
    )
    val borderColor by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primary
            isEmpty -> OnInk.copy(alpha = 0.36f)
            else -> OnInk.copy(alpha = 0.18f)
        },
        tween(200),
        label = "shortcutOrbBorder"
    )
    val iconTint by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.onPrimaryContainer
            isEmpty -> OnInk.copy(alpha = 0.65f)
            else -> OnInk
        },
        tween(200),
        label = "shortcutOrbTint"
    )
    val iconRes = if (isEmpty) R.drawable.ic_plus else shortcut.iconRes
    val iconSizeDp = with(density) { (rect.width() * 0.48f).toDp() }

    Box(
        modifier = Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(with(density) { rect.width().coerceAtLeast(0f).toDp() }, with(density) { rect.height().coerceAtLeast(0f).toDp() })
            .alpha(if (isEmpty && !selected) 0.72f else 1f)
            .clip(CircleShape)
            .background(fillColor)
            .border(if (selected) 2.5.dp else 1.2.dp, borderColor, CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = "$slotLabel: $shortcutName"
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        AppIcon(icon = iconRes, tint = iconTint, size = iconSizeDp)
    }
}

@Composable
private fun EmptySlotPill(
    rect: RectF,
    label: String,
    selected: Boolean,
    tag: String
) {
    val density = LocalDensity.current
    val shape = RoundedCornerShape(18.dp)
    val borderColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else OnInk.copy(alpha = 0.42f),
        tween(200),
        label = "slotBorder"
    )
    val fillColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.28f),
        tween(200),
        label = "slotFill"
    )
    val contentColor = if (selected) OnInk else OnInk.copy(alpha = 0.88f)
    Box(
        modifier = Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(with(density) { rect.width().coerceAtLeast(0f).toDp() }, with(density) { rect.height().coerceAtLeast(0f).toDp() })
            .defaultMinSize(minHeight = MIN_TOUCH_SIZE)
            .clip(shape)
            .background(fillColor)
            .border(if (selected) 2.dp else 1.2.dp, borderColor, shape)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppIcon(R.drawable.ic_plus, tint = contentColor, size = 16.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SelectionZoneFrame(
    rect: RectF,
    selected: Boolean,
    dragging: Boolean,
    columns: Int,
    rows: Int,
    allowCorners: Boolean,
    allowHorizontalEdges: Boolean,
    allowVerticalEdges: Boolean,
    activeHandle: ResizeHandle?,
    animate: Boolean,
    cellPadPx: Float = 0f,
    colCellRatio: Float = 1f,
    colGapRatio: Float = 0f,
    rowCellRatio: Float = 1f,
    rowGapRatio: Float = 0f
) {
    val density = LocalDensity.current
    val onInk = OnInk
    val primaryColor = MaterialTheme.colorScheme.primary
    val spec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    val animX by animateFloatAsState(rect.left, spec, label = "zoneLeft")
    val animY by animateFloatAsState(rect.top, spec, label = "zoneTop")
    val animW by animateFloatAsState(rect.width(), spec, label = "zoneWidth")
    val animH by animateFloatAsState(rect.height(), spec, label = "zoneHeight")
    val x = if (animate) animX else rect.left
    val y = if (animate) animY else rect.top
    val boxW = if (animate) animW else rect.width()
    val boxH = if (animate) animH else rect.height()

    val frameColor by animateColorAsState(
        when {
            dragging || activeHandle != null -> primaryColor
            selected -> onInk.copy(alpha = 0.96f)
            else -> onInk.copy(alpha = 0.2f)
        },
        tween(180),
        label = "zoneColor"
    )
    val fillAlpha by animateFloatAsState(if (selected) 0.06f else 0f, tween(180), label = "zoneFill")

    val cornerPaths = remember { Array(4) { Path() } }
    val frameDraw = remember(density) {
        with(density) {
            object {
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                val borderStroke = Stroke(1.dp.toPx())
                val gridStrokeWidth = 1.dp.toPx()
                val gridPad = 4.dp.toPx()
                val cornerRadiusMax = 18.dp.toPx()
                val armMax = 15.dp.toPx()
                val armMin = 4.dp.toPx()
                val cornerStrokeNormal = Stroke(3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val cornerStrokeActive = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val pillHalfMax = 12.dp.toPx()
                val pillMinSpan = 8.dp.toPx()
                val edgePillWidthNormal = 2.8.dp.toPx()
                val edgePillWidthActive = 3.8.dp.toPx()
            }
        }
    }

    Canvas(
        Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(with(density) { boxW.coerceAtLeast(0f).toDp() }, with(density) { boxH.coerceAtLeast(0f).toDp() })
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val corner = maxOf(0f, minOf(frameDraw.cornerRadiusMax, minOf(size.width, size.height) * 0.28f))
        if (fillAlpha > 0f) {
            drawRoundRect(
                color = onInk.copy(alpha = fillAlpha),
                cornerRadius = CornerRadius(corner)
            )
        }
        if (!selected) {
            drawRoundRect(
                color = frameColor,
                cornerRadius = CornerRadius(corner),
                style = frameDraw.borderStroke
            )
            return@Canvas
        }

        drawRoundRect(
            color = frameColor.copy(alpha = 0.28f),
            cornerRadius = CornerRadius(corner),
            style = frameDraw.borderStroke
        )

        if (columns > 1 || rows > 1) {
            val gPad = frameDraw.gridPad
            if (columns > 1) {
                val useInnerW = cellPadPx > 0f && size.width > cellPadPx * 2f + 1f && colCellRatio > 0f
                val totalColUnits = columns * colCellRatio + (columns - 1) * colGapRatio
                val innerW = size.width - cellPadPx * 2f
                for (c in 1 until columns) {
                    val gx = if (useInnerW && totalColUnits > 0f) {
                        cellPadPx + innerW * ((c * colCellRatio + (c - 0.5f) * colGapRatio) / totalColUnits)
                    } else {
                        size.width * c / columns
                    }
                    drawLine(
                        color = frameColor.copy(alpha = 0.32f),
                        start = Offset(gx, gPad),
                        end = Offset(gx, size.height - gPad),
                        strokeWidth = frameDraw.gridStrokeWidth,
                        pathEffect = frameDraw.dash
                    )
                }
            }
            if (rows > 1) {
                val useInnerH = cellPadPx > 0f && size.height > cellPadPx * 2f + 1f && rowCellRatio > 0f
                val totalRowUnits = rows * rowCellRatio + (rows - 1) * rowGapRatio
                val innerH = size.height - cellPadPx * 2f
                for (r in 1 until rows) {
                    val gy = if (useInnerH && totalRowUnits > 0f) {
                        cellPadPx + innerH * ((r * rowCellRatio + (r - 0.5f) * rowGapRatio) / totalRowUnits)
                    } else {
                        size.height * r / rows
                    }
                    drawLine(
                        color = frameColor.copy(alpha = 0.32f),
                        start = Offset(gPad, gy),
                        end = Offset(size.width - gPad, gy),
                        strokeWidth = frameDraw.gridStrokeWidth,
                        pathEffect = frameDraw.dash
                    )
                }
            }
        }

        if (allowCorners) {
            val arm = minOf(frameDraw.armMax, (minOf(size.width, size.height) - corner * 2f).coerceAtLeast(frameDraw.armMin) * 0.45f)
            val c2 = corner * 2f

            fun cornerStroke(handle: ResizeHandle): Stroke =
                if (activeHandle == handle) frameDraw.cornerStrokeActive else frameDraw.cornerStrokeNormal

            fun cornerColor(handle: ResizeHandle): Color =
                if (activeHandle == handle) primaryColor else frameColor

            val tl = cornerPaths[0].apply {
                rewind()
                moveTo(0f, corner + arm)
                lineTo(0f, corner)
                arcTo(Rect(0f, 0f, c2, c2), 180f, 90f, false)
                lineTo(corner + arm, 0f)
            }
            val tr = cornerPaths[1].apply {
                rewind()
                moveTo(size.width - corner - arm, 0f)
                lineTo(size.width - corner, 0f)
                arcTo(Rect(size.width - c2, 0f, size.width, c2), -90f, 90f, false)
                lineTo(size.width, corner + arm)
            }
            val br = cornerPaths[2].apply {
                rewind()
                moveTo(size.width, size.height - corner - arm)
                lineTo(size.width, size.height - corner)
                arcTo(Rect(size.width - c2, size.height - c2, size.width, size.height), 0f, 90f, false)
                lineTo(size.width - corner - arm, size.height)
            }
            val bl = cornerPaths[3].apply {
                rewind()
                moveTo(corner + arm, size.height)
                lineTo(corner, size.height)
                arcTo(Rect(0f, size.height - c2, c2, size.height), 90f, 90f, false)
                lineTo(0f, size.height - corner - arm)
            }
            drawPath(tl, cornerColor(ResizeHandle.TOP_LEFT), style = cornerStroke(ResizeHandle.TOP_LEFT))
            drawPath(tr, cornerColor(ResizeHandle.TOP_RIGHT), style = cornerStroke(ResizeHandle.TOP_RIGHT))
            drawPath(br, cornerColor(ResizeHandle.BOTTOM_RIGHT), style = cornerStroke(ResizeHandle.BOTTOM_RIGHT))
            drawPath(bl, cornerColor(ResizeHandle.BOTTOM_LEFT), style = cornerStroke(ResizeHandle.BOTTOM_LEFT))
        }

        val cx = size.width / 2f
        val cy = size.height / 2f
        val hPillHalf = minOf(frameDraw.pillHalfMax, (size.width - corner * 2f).coerceAtLeast(frameDraw.pillMinSpan) * 0.24f)
        val vPillHalf = minOf(frameDraw.pillHalfMax, (size.height - corner * 2f).coerceAtLeast(frameDraw.pillMinSpan) * 0.24f)

        if (allowVerticalEdges && hPillHalf > 2f) {
            drawLine(
                color = if (activeHandle == ResizeHandle.TOP) primaryColor else frameColor,
                start = Offset(cx - hPillHalf, 0f),
                end = Offset(cx + hPillHalf, 0f),
                strokeWidth = if (activeHandle == ResizeHandle.TOP) frameDraw.edgePillWidthActive else frameDraw.edgePillWidthNormal,
                cap = StrokeCap.Round
            )
            drawLine(
                color = if (activeHandle == ResizeHandle.BOTTOM) primaryColor else frameColor,
                start = Offset(cx - hPillHalf, size.height),
                end = Offset(cx + hPillHalf, size.height),
                strokeWidth = if (activeHandle == ResizeHandle.BOTTOM) frameDraw.edgePillWidthActive else frameDraw.edgePillWidthNormal,
                cap = StrokeCap.Round
            )
        }
        if (allowHorizontalEdges && vPillHalf > 2f) {
            drawLine(
                color = if (activeHandle == ResizeHandle.LEFT) primaryColor else frameColor,
                start = Offset(0f, cy - vPillHalf),
                end = Offset(0f, cy + vPillHalf),
                strokeWidth = if (activeHandle == ResizeHandle.LEFT) frameDraw.edgePillWidthActive else frameDraw.edgePillWidthNormal,
                cap = StrokeCap.Round
            )
            drawLine(
                color = if (activeHandle == ResizeHandle.RIGHT) primaryColor else frameColor,
                start = Offset(size.width, cy - vPillHalf),
                end = Offset(size.width, cy + vPillHalf),
                strokeWidth = if (activeHandle == ResizeHandle.RIGHT) frameDraw.edgePillWidthActive else frameDraw.edgePillWidthNormal,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun SmartCenterGuides(
    guides: SnapResult,
    frameLeft: Float,
    frameTop: Float,
    unit: Float,
    screenCenterY: Float
) {
    val accent = Accent
    val density = LocalDensity.current
    val guideDraw = remember(density) {
        with(density) {
            object {
                val centerWidth = 1.75.dp.toPx()
                val sideWidth = 1.dp.toPx()
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                val dotRadius = 3.5.dp.toPx()
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        guides.guideX?.let { x ->
            val px = frameLeft + x * unit
            val isCenter = abs(x - 0.5f) < 0.005f
            drawLine(
                color = if (isCenter) accent else accent.copy(alpha = 0.78f),
                start = Offset(px, 0f),
                end = Offset(px, size.height),
                strokeWidth = if (isCenter) guideDraw.centerWidth else guideDraw.sideWidth,
                pathEffect = if (isCenter) null else guideDraw.dash
            )
            if (isCenter) {
                drawCircle(color = accent, radius = guideDraw.dotRadius, center = Offset(px, size.height / 2f))
            }
        }
        guides.guideY?.let { y ->
            val py = frameTop + y * unit
            val isCenter = abs(y - screenCenterY) < 0.005f
            drawLine(
                color = if (isCenter) accent else accent.copy(alpha = 0.78f),
                start = Offset(0f, py),
                end = Offset(size.width, py),
                strokeWidth = if (isCenter) guideDraw.centerWidth else guideDraw.sideWidth,
                pathEffect = if (isCenter) null else guideDraw.dash
            )
            if (isCenter) {
                drawCircle(color = accent, radius = guideDraw.dotRadius, center = Offset(size.width / 2f, py))
            }
        }
    }
}

private data class PartitionedExtents(
    val clockRaw: RectF?,
    val gridRaw: RectF?,
    val inlineRaw: RectF?,
    val itemBounds: Map<Int, ItemBounds>
)

private fun distinctRowCount(bounds: List<ItemBounds>): Int {
    if (bounds.isEmpty()) return 1
    val tops = bounds.map { it.top }.sorted()
    var rows = 1
    var lastTop = tops[0]
    for (i in 1 until tops.size) {
        if (tops[i] - lastTop > 0.04f) {
            rows++
            lastTop = tops[i]
        }
    }
    return rows
}

private fun RectF.padded(pad: Float): RectF =
    RectF(left - pad, top - pad, right + pad, bottom + pad)

private fun RectF.unpadded(pad: Float): RectF {
    val l = left + pad
    val r = right - pad
    val t = top + pad
    val b = bottom - pad
    return if (l <= r && t <= b) RectF(l, t, r, b) else RectF(this)
}

private fun RectF.containsWithSlop(position: Offset, slop: Float): Boolean =
    position.x >= left - slop && position.x <= right + slop && position.y >= top - slop && position.y <= bottom + slop

private fun RectF.toBounds(originX: Float, originY: Float, unit: Float): ItemBounds =
    ItemBounds((left - originX) / unit, (top - originY) / unit, (right - originX) / unit, (bottom - originY) / unit)

private fun rectOverlapArea(a: RectF, b: RectF): Float {
    val ox = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0f)
    val oy = (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).coerceAtLeast(0f)
    return ox * oy
}

private fun maxNonOverlappingFactor(
    desiredFactor: Float,
    minFactorBound: Float,
    maxFactorBound: Float,
    startRaw: RectF,
    obstacles: List<RectF>,
    rectForFactor: (Float) -> RectF
): Float {
    val loBound = minOf(minFactorBound, 1f)
    val hiBound = maxOf(1f, maxFactorBound)
    val clamped = desiredFactor.coerceIn(loBound, hiBound)
    if (clamped <= 1f || obstacles.isEmpty()) return clamped

    fun collides(f: Float): Boolean {
        val cand = rectForFactor(f)
        return obstacles.any { obs ->
            rectOverlapArea(cand, obs) > rectOverlapArea(startRaw, obs) + 1f
        }
    }

    if (!collides(clamped)) return clamped
    var lo = 1f
    var hi = clamped
    repeat(8) {
        val mid = (lo + hi) * 0.5f
        if (collides(mid)) hi = mid else lo = mid
    }
    return lo
}

private val BOX_PAD = 6.dp
private val SLOT_GAP = 12.dp
private val FRAME_EDGE_PAD = 10.dp
private val GRID_PLACEHOLDER_HEIGHT = 48.dp
private val INLINE_PLACEHOLDER_HEIGHT = 48.dp
private val MIN_TOUCH_SIZE = 48.dp
private val SHORTCUT_MIN_SIZE = 30.dp
private val SHORTCUT_MAX_SIZE = 52.dp
private val HANDLE_HIT_OUTER = 18.dp
private val HANDLE_HIT_INNER = 16.dp
private val HANDLE_PILL_HALF_SPAN = 26.dp
private const val SHORTCUT_WIDTH_RATIO = 0.135f
private const val SHORTCUT_BOTTOM_RATIO = 0.036f
private const val SHORTCUT_SIDE_RATIO = 0.068f
private const val INLINE_PLACEHOLDER_RATIO = 0.72f
private const val HORIZONTAL_EDGE = 0.0225f
private const val MIN_CLOCK_SCALE = 0.45f
private const val MAX_CLOCK_SCALE = 1.85f
private const val MIN_CLOCK_STRETCH = 0.45f
private const val MAX_CLOCK_STRETCH = 1.75f

@Composable
private fun GridPositionToggleButton(
    widgetsAbove: Boolean,
    centerX: Float,
    centerY: Float,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val buttonSize = 34.dp
    val buttonPx = with(density) { buttonSize.toPx() }
    val leftPx = (centerX - buttonPx / 2f).roundToInt()
    val topPx = (centerY - buttonPx / 2f).roundToInt()
    val iconRes = if (widgetsAbove) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up
    val desc = stringResource(
        if (widgetsAbove) R.string.action_move_widgets_below else R.string.action_move_widgets_above
    )

    Box(
        modifier = modifier
            .offset { IntOffset(leftPx, topPx) }
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            shadowElevation = 3.dp,
            tonalElevation = 2.dp,
            modifier = Modifier
                .size(buttonSize)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true),
                    role = Role.Button,
                    onClick = onToggle
                )
                .semantics {
                    contentDescription = desc
                    role = Role.Button
                }
                .testTag("grid_position_toggle_button")
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
