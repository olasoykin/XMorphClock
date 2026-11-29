package com.drdisagree.xmorphclock.domain.editor

import com.drdisagree.xmorphclock.domain.model.ClockFace
import com.drdisagree.xmorphclock.domain.model.ElementSpec
import com.drdisagree.xmorphclock.domain.model.FaceAlign
import com.drdisagree.xmorphclock.domain.model.FaceChangeStyle
import com.drdisagree.xmorphclock.domain.model.FaceGrid
import com.drdisagree.xmorphclock.domain.model.FaceImage
import com.drdisagree.xmorphclock.domain.model.FaceLayer
import com.drdisagree.xmorphclock.domain.model.FaceLayerType
import com.drdisagree.xmorphclock.domain.model.FaceNode
import com.drdisagree.xmorphclock.domain.model.FacePlacement
import com.drdisagree.xmorphclock.domain.model.FaceSleepStyle
import com.drdisagree.xmorphclock.domain.model.LayerNode
import com.drdisagree.xmorphclock.domain.model.StackNode

object CustomFaces {

    const val ELEMENT_CATEGORY = "element"
    const val MINE_CATEGORY = "mine"
    const val OWNED_CATEGORY = "owned"
    const val GROUP_CATEGORY = "group"
    const val PHOTO_CATEGORY = "photos"
    const val LARGE_CATEGORY = "large"

    fun isPrivate(face: ClockFace): Boolean =
        face.category == ELEMENT_CATEGORY || face.category == OWNED_CATEGORY || face.category == GROUP_CATEGORY

    fun element(name: String, specs: List<ElementSpec>): ClockFace? {
        if (specs.isEmpty()) return null
        val layers = specs.mapIndexed { index, spec -> spec.layer.copy(id = ELEMENT_ID + index) }
        fun tree(scale: Float, placement: FacePlacement): FaceNode {
            val nodes = specs.mapIndexed { index, spec -> LayerNode(ELEMENT_ID + index, spec.size * scale) }
            return if (nodes.size == 1) nodes.first().copy(placement = placement) else StackNode(children = nodes, placement = placement)
        }
        return ClockFace(
            name = name,
            layers = layers,
            large = tree(1f, FacePlacement(CENTER_X, 0f, FaceAlign.CENTER)),
            small = tree(SMALL_SCALE, FacePlacement(EDGE_X, 0f, FaceAlign.START)),
            category = ELEMENT_CATEGORY
        )
    }

    fun text(name: String, text: String): ClockFace {
        val layer = FaceLayer(
            id = TEXT_ID,
            type = FaceLayerType.TEXT,
            format = text,
            font = TEXT_FONT,
            weight = TEXT_WEIGHT,
            width = TEXT_WIDTH,
            height = TEXT_HEIGHT,
            color = WHITE,
            change = FaceChangeStyle.FADE,
            sleepStyle = FaceSleepStyle.THIN
        )
        return ClockFace(
            name = name,
            layers = listOf(layer),
            large = LayerNode(TEXT_ID, TEXT_LARGE, placement = FacePlacement(CENTER_X, 0f, FaceAlign.CENTER)),
            small = LayerNode(TEXT_ID, TEXT_SMALL, placement = FacePlacement(EDGE_X, 0f, FaceAlign.START)),
            span = TEXT_SPAN,
            category = ELEMENT_CATEGORY
        )
    }

    fun image(
        name: String,
        image: FaceImage,
        targetSpan: Int? = null,
        targetRowSpan: Int? = null
    ): ClockFace {
        val span = targetSpan?.coerceIn(1, FaceGrid.ROW_CELLS)
            ?: if (image.aspect > WIDE_ASPECT) WIDE_SPAN else IMAGE_SPAN
        val rowSpan = targetRowSpan?.coerceIn(1, WidgetGrids.MAX_GRID_ROWS) ?: 1
        val w = FaceGrid.width(span)
        val h = FaceGrid.height(rowSpan)
        val aspect = if (targetSpan != null || targetRowSpan != null) {
            (w / h).coerceAtLeast(0.1f)
        } else {
            image.aspect
        }
        val layer = FaceLayer(
            id = IMAGE_ID,
            type = FaceLayerType.IMAGE,
            format = image.id,
            aspect = aspect,
            radius = IMAGE_RADIUS,
            change = FaceChangeStyle.NONE,
            sleepStyle = FaceSleepStyle.NONE,
            sleepOpacity = 0f
        )
        val largeNode = StackNode(
            width = w,
            height = h,
            children = listOf(
                LayerNode(
                    id = IMAGE_ID,
                    size = w,
                    placement = FacePlacement(0f, 0f, FaceAlign.CENTER)
                )
            ),
            placement = FacePlacement(CENTER_X, 0f, FaceAlign.CENTER)
        )
        val smallW = w * SMALL_SCALE
        val smallH = h * SMALL_SCALE
        val smallNode = StackNode(
            width = smallW,
            height = smallH,
            children = listOf(
                LayerNode(
                    id = IMAGE_ID,
                    size = smallW,
                    placement = FacePlacement(0f, 0f, FaceAlign.CENTER)
                )
            ),
            placement = FacePlacement(EDGE_X, 0f, FaceAlign.START)
        )
        return ClockFace(
            name = name,
            layers = listOf(layer),
            large = largeNode,
            small = smallNode,
            span = span,
            rowSpan = rowSpan,
            category = ELEMENT_CATEGORY
        )
    }

    private const val TEXT_ID = "text"
    private const val ELEMENT_ID = "e"
    private const val SMALL_SCALE = 0.62f
    private const val IMAGE_ID = "image"
    private const val TEXT_FONT = "res:google_sans_flex?opsz=144"
    private const val TEXT_WEIGHT = 500
    private const val TEXT_WIDTH = 100
    private const val TEXT_HEIGHT = 700
    private const val WHITE = "#FFFFFF"
    private const val TEXT_LARGE = 0.06f
    private const val TEXT_SMALL = 0.036f
    private const val TEXT_SPAN = 4
    private const val IMAGE_RADIUS = 0.14f
    private const val IMAGE_SPAN = 2
    private const val WIDE_SPAN = 4
    private const val WIDE_ASPECT = 1.6f
    private const val CENTER_X = 0.5f
    private const val EDGE_X = 0.0225f
}
