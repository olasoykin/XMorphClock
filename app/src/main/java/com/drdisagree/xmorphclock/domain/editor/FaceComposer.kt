package com.drdisagree.xmorphclock.domain.editor

import com.drdisagree.xmorphclock.domain.model.ClockFace
import com.drdisagree.xmorphclock.domain.model.ColumnNode
import com.drdisagree.xmorphclock.domain.model.ComposedFaces
import com.drdisagree.xmorphclock.domain.model.CompositionItem
import com.drdisagree.xmorphclock.domain.model.FaceNode
import com.drdisagree.xmorphclock.domain.model.FacePlacement
import com.drdisagree.xmorphclock.domain.model.ItemState
import com.drdisagree.xmorphclock.domain.model.LayerNode
import com.drdisagree.xmorphclock.domain.model.RowNode
import com.drdisagree.xmorphclock.domain.model.StackNode

object FaceComposer {

    private val ITEM = Regex("^i(\\d+)\\.")

    fun prefix(id: Int): String = "i$id."

    fun itemOf(layerId: String): Int? = ITEM.find(layerId)?.groupValues?.get(1)?.toInt()

    fun isClockLayer(layerId: String): Boolean = itemOf(layerId) == null

    fun clockOnly(face: ClockFace, resetVerticalOffset: Boolean = false): ClockFace {
        val clockLayers = face.layers.filter { isClockLayer(it.id) }
        val hasWidgets = clockLayers.size != face.layers.size
        if (!hasWidgets && !resetVerticalOffset) return face

        fun findClockChild(root: FaceNode?): FaceNode? {
            if (root == null) return null
            if (root is StackNode) {
                val hasNonClockSibling = root.children.any { node ->
                    val first = firstLayer(node)
                    first != null && !isClockLayer(first)
                }
                if (hasNonClockSibling) {
                    val matching = root.children.firstOrNull { node ->
                        val first = firstLayer(node) ?: return@firstOrNull false
                        isClockLayer(first)
                    }
                    if (matching != null) return matching
                } else if (
                    root.children.size == 1 &&
                    root.width == null &&
                    root.height == null &&
                    root.placement == FacePlacement()
                ) {
                    return root.children[0]
                }
            }
            return root
        }

        fun normalize(node: FaceNode?): FaceNode? {
            val child = findClockChild(node) ?: return null
            return if (resetVerticalOffset && child.placement.y != 0f) {
                placed(child, child.placement.copy(y = 0f))
            } else {
                child
            }
        }

        val largeNode = normalize(face.large) ?: face.large
        val smallNode = normalize(face.small) ?: face.small
        return face.copy(
            layers = clockLayers,
            large = largeNode,
            small = smallNode,
            aodLarge = normalize(face.aodLarge),
            aodSmall = normalize(face.aodSmall)
        )
    }

    fun compose(parts: ComposedFaces): ClockFace {
        val clock = parts.clock
        val items = parts.composition.items
        if (items.size == 1 && items[0].clock && items[0].isDefault) return clock
        val entries = items.mapNotNull { item ->
            val rawFace = if (item.clock) clock else parts.widgets[item.style] ?: return@mapNotNull null
            val face = if (item.clock) rawFace else resizedWidgetFace(item, rawFace)
            item to face
        }
        fun rename(item: CompositionItem, node: FaceNode): FaceNode = if (item.clock) node else ids(node) { prefix(item.id) + it }
        fun tree(state: ItemState, pick: (ClockFace, Boolean) -> FaceNode, place: (CompositionItem, FaceNode) -> FacePlacement): FaceNode = StackNode(
            children = entries.map { (item, face) ->
                val effectiveScale = if (item.clock) item.scale(state) else item.largeScale
                val scaled = FaceEditor.scaleNode(pick(face, item.clock), effectiveScale)
                val node = if (item.clock) {
                    FaceEditor.stretchNode(scaled, face.layers, item.widthStretch(state), item.heightStretch(state))
                } else {
                    scaled
                }
                val placement = place(item, node)
                placed(rename(item, node), if (item.visible(state)) placement else placement.copy(hidden = true))
            }
        )
        val aod = items.any { it.hasAod } || entries.any { (_, face) -> face.aodLarge != null || face.aodSmall != null }
        return clock.copy(
            layers = entries.flatMap { (item, face) -> if (item.clock) face.layers else face.layers.map { it.copy(id = prefix(item.id) + it.id) } },
            large = tree(ItemState.LARGE, { f, _ -> f.large }) { item, node -> item.large ?: node.placement },
            small = tree(ItemState.SMALL, { f, isClock -> if (isClock) f.small else f.large }) { item, node -> item.small ?: node.placement },
            aodLarge = if (aod) tree(ItemState.AOD_LARGE, { f, _ -> f.aodLarge ?: f.large }) { item, node -> item.placement(ItemState.AOD_LARGE) ?: node.placement } else null,
            aodSmall = if (aod) tree(ItemState.AOD_SMALL, { f, isClock -> if (isClock) f.aodSmall ?: f.small else f.aodLarge ?: f.large }) { item, node -> item.placement(ItemState.AOD_SMALL) ?: node.placement } else null
        )
    }

    private fun resizedWidgetFace(item: CompositionItem, face: ClockFace): ClockFace {
        val targetSpan = item.span?.coerceIn(1, com.drdisagree.xmorphclock.domain.model.FaceGrid.ROW_CELLS)
        val targetRowSpan = item.rowSpan?.coerceIn(1, WidgetGrids.MAX_GRID_ROWS)
        if (targetSpan == null && targetRowSpan == null) return face
        val effectiveSpan = targetSpan ?: face.span.coerceIn(1, com.drdisagree.xmorphclock.domain.model.FaceGrid.ROW_CELLS)
        val effectiveRowSpan = targetRowSpan ?: face.rowSpan.coerceIn(1, WidgetGrids.MAX_GRID_ROWS)
        if (effectiveSpan == face.span && effectiveRowSpan == face.rowSpan &&
            (face.large as? StackNode)?.width != null &&
            (face.large as? StackNode)?.height != null
        ) {
            return face
        }
        val targetW = com.drdisagree.xmorphclock.domain.model.FaceGrid.width(effectiveSpan)
        val targetH = com.drdisagree.xmorphclock.domain.model.FaceGrid.height(effectiveRowSpan)
        val baseStack = face.large as? StackNode
        val baseW = baseStack?.width ?: com.drdisagree.xmorphclock.domain.model.FaceGrid.width(face.span.coerceIn(1, com.drdisagree.xmorphclock.domain.model.FaceGrid.ROW_CELLS))
        val baseH = baseStack?.height ?: com.drdisagree.xmorphclock.domain.model.FaceGrid.height(face.rowSpan.coerceIn(1, WidgetGrids.MAX_GRID_ROWS))

        val layersById = face.layers.associateBy { it.id }
        val bgIds = HashSet<String>()
        if (baseStack != null) {
            baseStack.children.forEach { child ->
                if (child is LayerNode) {
                    val layer = layersById[child.id]
                    if (layer != null &&
                        (layer.type == com.drdisagree.xmorphclock.domain.model.FaceLayerType.CARD ||
                            layer.type == com.drdisagree.xmorphclock.domain.model.FaceLayerType.IMAGE) &&
                        child.size >= baseW * 0.85f
                    ) {
                        bgIds.add(child.id)
                    }
                }
            }
        } else if (face.large is LayerNode && layersById[face.large.id]?.type == com.drdisagree.xmorphclock.domain.model.FaceLayerType.IMAGE) {
            bgIds.add(face.large.id)
        }

        val scaleX = if (baseW > 0f) targetW / baseW else 1f
        val scaleY = if (baseH > 0f) targetH / baseH else 1f
        val contentScale = minOf(scaleX, scaleY)
        val targetAspect = (targetW / targetH).coerceAtLeast(0.05f)

        val updatedLayers = face.layers.map { layer ->
            if (layer.id in bgIds) layer.copy(aspect = targetAspect) else layer
        }

        fun resizeNode(node: FaceNode): FaceNode {
            if (node is StackNode && node.width != null) {
                val nBaseW = node.width
                val nBaseH = node.height ?: baseH
                val nScaleX = if (nBaseW > 0f) targetW / nBaseW else 1f
                val nScaleY = if (nBaseH > 0f) targetH / nBaseH else 1f
                val nContentScale = minOf(nScaleX, nScaleY)
                val nextChildren = node.children.map { child ->
                    if (child is LayerNode && child.id in bgIds) {
                        child.copy(
                            size = targetW,
                            placement = FacePlacement(0f, 0f, com.drdisagree.xmorphclock.domain.model.FaceAlign.CENTER)
                        )
                    } else {
                        val scaledChild = FaceEditor.scaleNode(child, nContentScale)
                        val maxX = (targetW * 0.45f).coerceAtLeast(0f)
                        val maxY = (targetH * 0.45f).coerceAtLeast(0f)
                        placed(
                            scaledChild,
                            scaledChild.placement.copy(
                                x = (scaledChild.placement.x * nContentScale).coerceIn(-maxX, maxX),
                                y = (scaledChild.placement.y * nContentScale).coerceIn(-maxY, maxY)
                            )
                        )
                    }
                }
                return node.copy(width = targetW, height = targetH, children = nextChildren)
            }
            if (node is LayerNode && node.id in bgIds) {
                return StackNode(
                    width = targetW,
                    height = targetH,
                    children = listOf(node.copy(size = targetW, placement = FacePlacement(0f, 0f, com.drdisagree.xmorphclock.domain.model.FaceAlign.CENTER))),
                    placement = node.placement
                )
            }
            val scaledRoot = FaceEditor.scaleNode(node, contentScale)
            return StackNode(
                width = targetW,
                height = targetH,
                children = listOf(placed(scaledRoot, FacePlacement(0f, 0f, com.drdisagree.xmorphclock.domain.model.FaceAlign.CENTER))),
                placement = node.placement
            )
        }

        val resizedLarge = resizeNode(face.large)
        return face.copy(
            layers = updatedLayers,
            large = resizedLarge,
            small = resizedLarge,
            aodLarge = face.aodLarge?.let(::resizeNode),
            aodSmall = face.aodSmall?.let(::resizeNode),
            span = effectiveSpan,
            rowSpan = effectiveRowSpan
        )
    }

    fun decompose(face: ClockFace, parts: ComposedFaces): ComposedFaces {
        val items = parts.composition.items
        if (items.size == 1 && items[0].clock && items[0].isDefault) return parts.copy(clock = face)
        val large = face.large as? StackNode ?: return parts
        val small = face.small as? StackNode ?: return parts
        fun child(root: FaceNode?, item: CompositionItem): FaceNode? = (root as? StackNode)?.children?.firstOrNull { node ->
            val first = firstLayer(node) ?: return@firstOrNull false
            if (item.clock) isClockLayer(first) else itemOf(first) == item.id
        }
        val clockItem = items.firstOrNull { it.clock }
        fun unscaled(node: FaceNode?, item: CompositionItem, state: ItemState): FaceNode? {
            val scale = (if (item.clock) item.scale(state) else item.largeScale).takeIf { it.isFinite() && it > 0f } ?: 1f
            return node?.let { FaceEditor.scaleNode(it, 1f / scale) }
        }
        val clockLayers = face.layers.filter { isClockLayer(it.id) }
        fun restoreClockNode(actual: FaceNode?, original: FaceNode, item: CompositionItem, state: ItemState): FaceNode? {
            actual ?: return null
            val scale = item.scale(state).takeIf { it.isFinite() && it > 0f } ?: 1f
            val wStretch = item.widthStretch(state).takeIf { it.isFinite() && it > 0f } ?: 1f
            val hStretch = item.heightStretch(state).takeIf { it.isFinite() && it > 0f } ?: 1f
            val expected = FaceEditor.stretchNode(
                FaceEditor.scaleNode(original, scale),
                parts.clock.layers,
                wStretch,
                hStretch
            )
            if (placed(expected, FacePlacement()) == placed(actual, FacePlacement())) {
                return placed(original, original.placement)
            }
            val unstretched = FaceEditor.stretchNode(actual, clockLayers, 1f / wStretch, 1f / hStretch)
            return placed(FaceEditor.scaleNode(unstretched, 1f / scale), original.placement)
        }
        val clock = clockItem?.let { item ->
            val largeChild = restoreClockNode(child(large, item), parts.clock.large, item, ItemState.LARGE)
            val smallChild = restoreClockNode(child(small, item), parts.clock.small, item, ItemState.SMALL)
            if (largeChild == null && smallChild == null) return@let null
            face.copy(
                layers = clockLayers,
                large = largeChild ?: parts.clock.large,
                small = smallChild ?: parts.clock.small,
                aodLarge = parts.clock.aodLarge?.let { own -> restoreClockNode(child(face.aodLarge, item), own, item, ItemState.AOD_LARGE) ?: own },
                aodSmall = parts.clock.aodSmall?.let { own -> restoreClockNode(child(face.aodSmall, item), own, item, ItemState.AOD_SMALL) ?: own }
            )
        } ?: parts.clock
        val widgets = parts.widgets.toMutableMap()
        val restored = HashSet<Int>()
        items.filterNot { it.clock }.forEach { item ->
            if (item.style in restored) return@forEach
            val original = parts.widgets[item.style] ?: return@forEach
            val prefix = prefix(item.id)
            val largeChild = unscaled(child(large, item), item, ItemState.LARGE)
            val smallChild = unscaled(child(small, item), item, ItemState.SMALL)
            if (largeChild == null && smallChild == null) return@forEach
            val expectedResized = resizedWidgetFace(item, original)
            val unprefixedLarge = largeChild?.let { placed(ids(it) { id -> id.removePrefix(prefix) }, expectedResized.large.placement) }
            val rebuiltLayers = face.layers.filter { it.id.startsWith(prefix) }.map { it.copy(id = it.id.removePrefix(prefix)) }
            if (item.span != null || item.rowSpan != null) {
                if (unprefixedLarge == expectedResized.large) {
                    val restoredLayers = rebuiltLayers.mapIndexed { idx, layer ->
                        val exp = expectedResized.layers.getOrNull(idx)
                        val orig = original.layers.getOrNull(idx)
                        if (exp != null && orig != null && layer.aspect == exp.aspect) {
                            layer.copy(aspect = orig.aspect)
                        } else {
                            layer
                        }
                    }
                    widgets[item.style] = if (restoredLayers == original.layers) original else original.copy(layers = restoredLayers)
                    restored += item.style
                    return@forEach
                }
            }
            val rebuilt = original.copy(
                layers = rebuiltLayers,
                large = largeChild?.let { placed(ids(it) { id -> id.removePrefix(prefix) }, original.large.placement) } ?: original.large,
                small = original.small
            )
            widgets[item.style] = rebuilt.copy(
                aodLarge = ItemGrouping.syncAod(rebuilt.large, original.aodLarge),
                aodSmall = ItemGrouping.syncAod(rebuilt.small, original.aodSmall)
            )
            restored += item.style
        }
        val placed = items.map { item ->
            fun shown(root: FaceNode?): FacePlacement? = child(root, item)?.placement?.takeUnless { it.hidden }
            fun spot(root: FaceNode?): FacePlacement? = child(root, item)?.placement?.copy(hidden = false)
            val hidden = buildSet {
                if (shown(large) == null) add(ItemState.LARGE)
                if (shown(small) == null) add(ItemState.SMALL)
                if (face.aodLarge != null && shown(face.aodLarge) == null) add(ItemState.AOD_LARGE)
                if (face.aodSmall != null && shown(face.aodSmall) == null) add(ItemState.AOD_SMALL)
            }
            item.copy(
                hidden = hidden,
                large = spot(large) ?: item.large,
                small = spot(small) ?: item.small,
                aodLarge = item.aodLarge,
                aodSmall = item.aodSmall
            )
        }
        return ComposedFaces(clock, widgets, parts.composition.copy(items = placed))
    }

    private fun firstLayer(node: FaceNode): String? = when (node) {
        is LayerNode -> node.id
        is RowNode -> node.children.firstNotNullOfOrNull(::firstLayer)
        is ColumnNode -> node.children.firstNotNullOfOrNull(::firstLayer)
        is StackNode -> node.children.firstNotNullOfOrNull(::firstLayer)
    }

    private fun placed(node: FaceNode, placement: FacePlacement): FaceNode = when (node) {
        is LayerNode -> node.copy(placement = placement)
        is RowNode -> node.copy(placement = placement)
        is ColumnNode -> node.copy(placement = placement)
        is StackNode -> node.copy(placement = placement)
    }

    private fun ids(node: FaceNode, rename: (String) -> String): FaceNode = when (node) {
        is LayerNode -> node.copy(id = rename(node.id))
        is RowNode -> node.copy(children = node.children.map { ids(it, rename) })
        is ColumnNode -> node.copy(children = node.children.map { ids(it, rename) })
        is StackNode -> node.copy(children = node.children.map { ids(it, rename) })
    }
}
