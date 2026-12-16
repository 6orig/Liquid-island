package com.liquidisland

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A small damped spring integrator (replaces androidx.dynamicanimation).
 * [damping] is the damping ratio: < 1 overshoots/bounces, 1 is critically damped.
 */
class Spring(
    var stiffness: Float = 400f,
    var damping: Float = 0.72f
) {
    var value = 0f
    var target = 0f
        private set
    var velocity = 0f

    fun animateTo(t: Float) {
        target = t
    }

    fun snapTo(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    /** Advances the spring by [dt] seconds. Returns true while it is still moving. */
    fun step(dt: Float): Boolean {
        if (value == target && velocity == 0f) return false
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, 1f / 240f)
            val a = -stiffness * (value - target) - 2f * damping * sqrt(stiffness) * velocity
            velocity += a * h
            value += velocity * h
            remaining -= h
        }
        if (abs(value - target) < 0.02f && abs(velocity) < 0.5f) {
            value = target
            velocity = 0f
            return false
        }
        return true
    }
}
