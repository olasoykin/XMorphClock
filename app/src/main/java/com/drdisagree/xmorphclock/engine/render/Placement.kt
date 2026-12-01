package com.drdisagree.xmorphclock.engine.render

import com.drdisagree.xmorphclock.domain.model.FaceAlign
import com.drdisagree.xmorphclock.domain.model.FaceTextEffect

internal class Placement(
    val left: Float,
    val top: Float,
    val size: Float,
    val alpha: Float,
    val rotation: Float,
    val capRatio: Float,
    val advances: FloatArray,
    val widthAxis: Float,
    val heightAxis: Float,
    val tracking: Float,
    val weight: Float,
    val color: Int,
    val lineHeight: Float,
    val stretch: Float,
    val stretchX: Float,
    val effect: FaceTextEffect,
    val hidden: Boolean = false,
    val tiltX: Float = 0f,
    val tiltY: Float = 0f,
    val drop: Float = 0f,
    val widthRatio: Float = sumFloats(advances),
    val lines: Int = 1,
    val align: FaceAlign = FaceAlign.START
)

internal fun sumFloats(values: FloatArray): Float {
    var total = 0f
    for (i in values.indices) total += values[i]
    return total
}
