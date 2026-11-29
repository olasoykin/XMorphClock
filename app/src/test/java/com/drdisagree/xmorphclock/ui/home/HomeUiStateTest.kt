package com.drdisagree.xmorphclock.ui.home

import com.drdisagree.xmorphclock.domain.model.ClockFace
import com.drdisagree.xmorphclock.domain.model.Composition
import com.drdisagree.xmorphclock.domain.model.FaceKind
import com.drdisagree.xmorphclock.domain.model.FacePlacement
import com.drdisagree.xmorphclock.domain.model.FacePreset
import com.drdisagree.xmorphclock.domain.model.LayerNode
import com.drdisagree.xmorphclock.domain.model.StackNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class HomeUiStateTest {

    private fun sampleFace(name: String, category: String = "small", height: Float? = null): ClockFace {
        val root = StackNode(
            height = height,
            children = listOf(LayerNode(id = "main", size = 0.1f, placement = FacePlacement()))
        )
        return ClockFace(
            name = name,
            layers = emptyList(),
            category = category,
            large = root,
            small = root
        )
    }

    @Test
    fun lazyDerivedPropertiesPreserveReferenceStabilityAndRefreshOnCopy() {
        val clockStyle = 0
        val widgetAStyle = 4000
        val widgetBStyle = 4001
        val faces = mapOf(
            FaceKind.CLOCK to listOf(FacePreset(clockStyle, sampleFace("Clock"))),
            FaceKind.WIDGET to listOf(
                FacePreset(widgetAStyle, sampleFace("Widget A")),
                FacePreset(widgetBStyle, sampleFace("Widget B"))
            )
        )
        val initial = HomeUiState(
            faces = faces,
            clockStyle = clockStyle,
            composition = Composition()
                .withClock()
                .add(widgetAStyle, FacePlacement(0.2f, 0.7f), FacePlacement(0.2f, 0.7f))
        )

        val firstGridRead = initial.gridWidgets
        val secondGridRead = initial.gridWidgets
        assertSame(firstGridRead, secondGridRead)
        assertEquals(1, firstGridRead.size)
        assertEquals(1, initial.gridCellsUsed)
        assertEquals("Widget A", initial.faceOf(widgetAStyle)?.name)
        assertNull(initial.faceOf(-999))

        val updated = initial.copy(
            composition = initial.composition.add(widgetBStyle, FacePlacement(0.4f, 0.7f), FacePlacement(0.4f, 0.7f))
        )
        assertEquals(2, updated.gridWidgets.size)
        assertEquals(2, updated.gridCellsUsed)
        assertEquals(1, initial.gridWidgets.size)
    }
}
