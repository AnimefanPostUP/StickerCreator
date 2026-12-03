package com.subspace.stickercreator.image

import org.opencv.core.Mat

/**
 * Results of replaying a list of steps (one image per step), keeping only the most recent
 * [maxStates] images in memory: full-size images per step add up fast (export: 16 MP float maps).
 */
internal class StepCache<T>(private val maxStates: Int) {
    private val steps = ArrayList<T>()
    private val states = ArrayList<Mat?>()

    /**
     * Prepares replaying [ops]: drops what no longer matches.
     * @return index of the first step to compute, and the state to start from (null = the base)
     */
    fun resume(ops: List<T>): Pair<Int, Mat?> {
        var k = 0
        while (k < steps.size && k < ops.size && steps[k] == ops[k]) k++
        while (steps.size > k) {
            steps.removeAt(steps.size - 1)
            states.removeAt(states.size - 1)?.release()
        }
        var j = k - 1
        while (j >= 0 && states[j] == null) j--
        return (j + 1) to (if (j >= 0) states[j] else null)
    }

    /** Stores the state after step [i] (computed from the previous one) and trims old states. */
    fun put(i: Int, op: T, state: Mat) {
        if (i < steps.size) {
            states[i]?.release()
            steps[i] = op
            states[i] = state
        } else {
            steps += op
            states += state
        }
        var kept = 0
        for (q in states.indices.reversed()) {
            if (states[q] == null) continue
            if (q > i) continue // not reached yet in this replay
            kept++
            if (kept > maxStates) {
                states[q]!!.release()
                states[q] = null
            }
        }
    }

    fun clear() {
        states.forEach { it?.release() }
        steps.clear()
        states.clear()
    }
}
