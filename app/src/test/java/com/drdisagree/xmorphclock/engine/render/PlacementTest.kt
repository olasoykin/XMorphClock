package com.drdisagree.xmorphclock.engine.render

import android.graphics.Color
import com.drdisagree.xmorphclock.domain.model.FaceTextEffect
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacementTest {

    @Test
    fun sumFloatsComputesAccurateTotalWithoutMutatingArray() {
        assertEquals(0f, sumFloats(floatArrayOf()), 0.0001f)
        assertEquals(1.75f, sumFloats(floatArrayOf(0.5f, 0.25f, 1.0f)), 0.0001f)
    }

    @Test
    fun placementPrecomputesWidthRatioFromAdvances() {
        val placement = Placement(
            left = 10f,
            top = 20f,
            size = 100f,
            alpha = 1f,
            rotation = 0f,
            capRatio = 0.7f,
            advances = floatArrayOf(0.42f, 0.38f, 0.15f, 0.42f, 0.41f),
            widthAxis = 100f,
            heightAxis = 100f,
            tracking = 0f,
            weight = 400f,
            color = Color.WHITE,
            lineHeight = 1f,
            stretch = 1f,
            stretchX = 1f,
            effect = FaceTextEffect.SOLID
        )

        assertEquals(1.78f, placement.widthRatio, 0.0001f)
    }
}
