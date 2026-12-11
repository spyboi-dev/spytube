package com.spytube.app.ui.components

import kotlin.math.abs

/** iOS-style rubber-band resistance for overscroll/overshoot distances. */
internal fun rubberBand(overshoot: Float, dimension: Float, constant: Float = 0.55f): Float {
    if (dimension <= 0f) return 0f
    return (overshoot * dimension * constant) / (dimension + constant * abs(overshoot))
}
