package com.drdisagree.xmorphclock.domain.editor

import com.drdisagree.xmorphclock.data.mapper.ClockFaceJsonMapper
import com.drdisagree.xmorphclock.data.mapper.CompositionJsonMapper
import com.drdisagree.xmorphclock.domain.model.ClockFace
import com.drdisagree.xmorphclock.domain.model.ComposedFaces
import com.drdisagree.xmorphclock.domain.model.Composition
import com.drdisagree.xmorphclock.domain.model.CompositionItem
import com.drdisagree.xmorphclock.domain.model.FaceAlign
import com.drdisagree.xmorphclock.domain.model.FacePlacement
import com.drdisagree.xmorphclock.domain.model.ItemState
import com.drdisagree.xmorphclock.domain.model.LayerNode
import com.drdisagree.xmorphclock.domain.model.StackNode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceComposerTest {

    @Test
    fun itemScaleRoundTrips() {
        val clock = load(CLOCK_DIR).first()
        val parts = ComposedFaces(clock, emptyMap(), Composition(listOf(CompositionItem(id = 0, clock = true, largeScale = 1.5f))))
        val composed = FaceComposer.compose(parts)
        val restored = FaceComposer.decompose(composed, parts)
        assertEquals(FaceComposer.compose(restored), composed)
    }

    @Test
    fun movingLoneClockItemPersists() {
        val clock = load(CLOCK_DIR).first()
        val parts = ComposedFaces(clock, emptyMap(), Composition(listOf(CompositionItem(id = 0, clock = true, large = FacePlacement(0.5f, 0f, FaceAlign.CENTER)))))
        val key = ItemGroups.keyOfItem(0, true)
        val moved = FaceEditor.moveGroup(FaceComposer.compose(parts), { ItemGroups.belongs(key, it) }, true, 0.1f, 0.2f)
        val restored = FaceComposer.decompose(moved, parts).composition.clockItem?.large
        assertEquals(0.6f, restored?.x ?: 0f, 0.0001f)
        assertEquals(0.2f, restored?.y ?: 0f, 0.0001f)
    }

    private fun load(dir: String): List<ClockFace> = File(dir)
        .listFiles { file -> file.extension == "json" }
        .orEmpty()
        .sortedBy { it.name }
        .map { file -> ClockFaceJsonMapper.fromJson(file.readText()).also { assertNotNull(file.name, it) }!! }

    @Test
    fun blockPresetsParseAndRoundTrip() {
        val blocks = load(WEATHER_DIR) + load(WIDGET_DIR)
        assertTrue(blocks.size >= 20)
        blocks.forEach { face -> assertEquals(face.name, face, ClockFaceJsonMapper.fromJson(ClockFaceJsonMapper.toJson(face))) }
    }

    @Test
    fun clockOnlyIsUnchanged() {
        val clock = load(CLOCK_DIR).first()
        assertSame(clock, FaceComposer.compose(ComposedFaces(clock, emptyMap(), Composition())))
    }

    @Test
    fun composeThenDecomposeRestoresParts() {
        val clock = load(CLOCK_DIR).first()
        val weather = load(WEATHER_DIR)
        val widgets = load(WIDGET_DIR)
        val faces = mapOf(3100 to weather[0], 4100 to widgets[0], 4101 to widgets[1])
        val composition = Composition()
            .add(3100, FacePlacement(0.5f, 0.7f, FaceAlign.CENTER), FacePlacement(0.0225f, 0.3f, FaceAlign.START))
            .add(4100, FacePlacement(0.3f, 0.9f, FaceAlign.CENTER), null)
            .add(4100, FacePlacement(0.7f, 0.9f, FaceAlign.END), null)
            .add(4101, null, null)
            .place(1, ItemState.AOD_LARGE, FacePlacement(0.5f, 0.4f, FaceAlign.CENTER))
        val parts = ComposedFaces(clock, faces, composition)
        val composed = FaceComposer.compose(parts)
        val roundTrip = ClockFaceJsonMapper.fromJson(ClockFaceJsonMapper.toJson(composed))!!
        val split = FaceComposer.decompose(roundTrip, parts)
        assertEquals(clock, split.clock)
        assertEquals(faces, split.widgets)
        split.composition.items.zip(composition.items).forEach { (after, before) ->
            assertEquals(before.id, after.id)
            before.large?.let { assertEquals(it, after.large) }
            before.aodLarge?.let { assertEquals(it, after.aodLarge) }
        }
    }

    @Test
    fun hiddenStatesRoundTrip() {
        val clock = load(CLOCK_DIR).first()
        val weather = load(WEATHER_DIR).first()
        val base = Composition().add(3100, FacePlacement(0.5f, 0.7f, FaceAlign.CENTER), null)
        val hidden = base.copy(items = base.items.map { if (it.clock) it.copy(hidden = setOf(ItemState.LARGE)) else it.copy(hidden = setOf(ItemState.AOD_LARGE, ItemState.AOD_SMALL)) })
        val parts = ComposedFaces(clock, mapOf(3100 to weather), hidden)
        val composed = FaceComposer.compose(parts)
        val split = FaceComposer.decompose(composed, parts)
        assertEquals(setOf(ItemState.LARGE), split.composition.items.first { it.clock }.hidden)
        assertEquals(setOf(ItemState.AOD_LARGE, ItemState.AOD_SMALL), split.composition.items.first { !it.clock }.hidden)
        assertEquals(clock, split.clock)
        val shown = split.copy(composition = split.composition.copy(items = split.composition.items.map { it.copy(hidden = emptySet()) }))
        val again = FaceComposer.decompose(FaceComposer.compose(shown), shown)
        assertTrue(again.composition.items.all { it.hidden.isEmpty() })
    }

    @Test
    fun compositionJsonRoundTrip() {
        val composition = Composition(gridCols = 3, gridRows = 2, inlineRows = 3)
            .add(3100, FacePlacement(0.5f, 0.7f, FaceAlign.CENTER), null)
            .place(0, ItemState.SMALL, FacePlacement(0.1f, 0.2f, FaceAlign.START))
            .copy(
                items = listOf(
                    CompositionItem(
                        id = 0,
                        clock = true,
                        largeScale = 1.25f,
                        largeWidthStretch = 1.3f,
                        largeHeightStretch = 0.85f
                    )
                )
            )
        assertEquals(composition, CompositionJsonMapper.fromJson(CompositionJsonMapper.toJson(composition)))
    }

    @Test
    fun widgetsKeepLargeNodeSizeInSmallAndAodSmall() {
        val clock = load(CLOCK_DIR).first()
        val baseWidget = load(WIDGET_DIR).first()
        val largeRoot = StackNode(children = listOf(LayerNode(id = "lbl", size = 0.16f)))
        val tinySmallRoot = StackNode(children = listOf(LayerNode(id = "lbl", size = 0.05f)))
        val customWidget = baseWidget.copy(large = largeRoot, small = tinySmallRoot, aodLarge = largeRoot, aodSmall = tinySmallRoot)

        val comp = Composition().add(4100, FacePlacement(0.5f, 0.7f, FaceAlign.CENTER), FacePlacement(0.5f, 0.5f, FaceAlign.CENTER))
        val composed = FaceComposer.compose(ComposedFaces(clock, mapOf(4100 to customWidget), comp))

        val smallWidgetNode = (composed.small as StackNode).children.last() as StackNode
        val smallLayer = smallWidgetNode.children.first() as LayerNode
        assertEquals(0.16f, smallLayer.size, 1e-4f)

        val aodSmallWidgetNode = (composed.aodSmall as StackNode).children.last() as StackNode
        val aodSmallLayer = aodSmallWidgetNode.children.first() as LayerNode
        assertEquals(0.16f, aodSmallLayer.size, 1e-4f)
    }

    @Test
    fun clockWidthAndHeightStretchAppliesAxesAndDecomposesCleanly() {
        val clock = load(CLOCK_DIR).first()
        val comp = Composition(
            listOf(
                CompositionItem(
                    id = 0,
                    clock = true,
                    largeScale = 1.15f,
                    largeWidthStretch = 1.25f,
                    largeHeightStretch = 0.85f
                )
            )
        )
        val parts = ComposedFaces(clock, emptyMap(), comp)
        val composed = FaceComposer.compose(parts)
        val restored = FaceComposer.decompose(composed, parts)
        assertEquals(clock, restored.clock)
        assertEquals(composed, FaceComposer.compose(restored))
    }

    @Test
    fun clockOnlyStripsWidgetsWhileKeepingClockAndScale() {
        val clock = load(CLOCK_DIR).first()
        val weather = load(WEATHER_DIR).first()
        val widget = load(WIDGET_DIR).first()
        val comp = Composition(
            items = listOf(
                CompositionItem(
                    id = 0,
                    clock = true,
                    largeScale = 1.2f,
                    smallScale = 0.9f,
                    largeWidthStretch = 1.15f
                )
            )
        )
            .add(3100, FacePlacement(0.5f, 0.7f, FaceAlign.CENTER), FacePlacement(0.5f, 0.5f, FaceAlign.CENTER))
            .add(4100, FacePlacement(0.3f, 0.8f, FaceAlign.CENTER), FacePlacement(0.3f, 0.6f, FaceAlign.CENTER))

        val composed = FaceComposer.compose(ComposedFaces(clock, mapOf(3100 to weather, 4100 to widget), comp))
        assertTrue(composed.layers.any { !FaceComposer.isClockLayer(it.id) })

        val stripped = FaceComposer.clockOnly(composed)
        assertTrue(stripped.layers.all { FaceComposer.isClockLayer(it.id) })
        assertEquals(clock.layers.size, stripped.layers.size)
        assertTrue((stripped.large as? StackNode)?.children?.size == (clock.large as? StackNode)?.children?.size || stripped.large !is StackNode)
    }

    @Test
    fun clockOnlyReturnsSameWhenNoWidgetsPresent() {
        val clock = load(CLOCK_DIR).first()
        assertSame(clock, FaceComposer.clockOnly(clock))
    }

    @Test
    fun clockOnlyResetsVerticalOffsetWithoutBreakingStackPresets() {
        val stackClock = load(CLOCK_DIR).first { node ->
            val root = node.large
            root is StackNode && root.children.size > 1
        }
        val composedLoneMoved = FaceComposer.compose(
            ComposedFaces(
                stackClock,
                emptyMap(),
                Composition(
                    listOf(
                        CompositionItem(
                            id = 0,
                            clock = true,
                            large = FacePlacement(0.5f, -0.32f, FaceAlign.CENTER),
                            small = FacePlacement(0.0225f, -0.15f, FaceAlign.START)
                        )
                    )
                )
            )
        )
        val previewFace = FaceComposer.clockOnly(composedLoneMoved, resetVerticalOffset = true)
        assertEquals(0f, previewFace.large.placement.y, 1e-5f)
        assertEquals(0f, previewFace.small.placement.y, 1e-5f)
        assertTrue(previewFace.large is StackNode)
        assertEquals((stackClock.large as StackNode).children.size, (previewFace.large as StackNode).children.size)
    }

    @Test
    fun widgetResizeProducesExpectedDimensionsAndRoundTrips() {
        val clock = load(CLOCK_DIR).first()
        val widget = load(WIDGET_DIR).first()
        val comp = Composition(gridCols = 4, gridRows = 4)
            .add(4100, FacePlacement(0.5f, 0.7f, FaceAlign.CENTER), FacePlacement(0.5f, 0.5f, FaceAlign.CENTER))
        val itemId = comp.items.last().id
        val resizedComp = comp.resizeWidget(itemId, span = 2, rowSpan = 2)

        val parts = ComposedFaces(clock, mapOf(4100 to widget), resizedComp)
        val composed = FaceComposer.compose(parts)
        val widgetNode = (composed.large as StackNode).children.last() as StackNode

        val expectedW = com.drdisagree.xmorphclock.domain.model.FaceGrid.width(2)
        val expectedH = com.drdisagree.xmorphclock.domain.model.FaceGrid.height(2)
        assertEquals(expectedW, widgetNode.width ?: 0f, 1e-4f)
        assertEquals(expectedH, widgetNode.height ?: 0f, 1e-4f)

        val bgLayer = composed.layers.first { it.id.startsWith(FaceComposer.prefix(itemId)) && it.type == com.drdisagree.xmorphclock.domain.model.FaceLayerType.CARD }
        assertEquals(expectedW / expectedH, bgLayer.aspect, 1e-3f)

        val restored = FaceComposer.decompose(composed, parts)
        assertEquals(widget, restored.widgets[4100])
        assertEquals(2, restored.composition.item(itemId)?.span)
        assertEquals(2, restored.composition.item(itemId)?.rowSpan)

        val cardChild = widgetNode.children.first { it is LayerNode && it.id.endsWith("card") || (it is LayerNode && composed.layers.first { l -> l.id == it.id }.type == com.drdisagree.xmorphclock.domain.model.FaceLayerType.CARD) }
        assertEquals(0f, cardChild.placement.x, 1e-5f)
    }

    @Test
    fun customImageInnerLayerStaysCenteredInsideStack() {
        val imageFace = CustomFaces.image(
            name = "Photo",
            image = com.drdisagree.xmorphclock.domain.model.FaceImage("img1", 1.0f),
            targetSpan = 2,
            targetRowSpan = 2
        )
        val largeStack = imageFace.large as StackNode
        val smallStack = imageFace.small as StackNode
        assertEquals(0f, largeStack.children.single().placement.x, 1e-5f)
        assertEquals(0f, largeStack.children.single().placement.y, 1e-5f)
        assertEquals(0f, smallStack.children.single().placement.x, 1e-5f)
        assertEquals(0f, smallStack.children.single().placement.y, 1e-5f)
    }

    private companion object {
        const val CLOCK_DIR = "src/main/assets/clock_faces"
        const val WEATHER_DIR = "src/main/assets/weather_faces"
        const val WIDGET_DIR = "src/main/assets/widget_faces"
    }
}
