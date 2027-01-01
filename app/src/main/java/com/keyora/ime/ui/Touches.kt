package com.keyora.ime.ui

import android.graphics.RectF
import android.os.SystemClock
import com.keyora.ime.features.GlideDecoder

/** One finger on the keyboard, from landing to lifting. */
internal class Touch(val cell: KeyCell, val downX: Float) {
    val downAt = SystemClock.uptimeMillis()
    var holdAt = 0L
    /** Where the selection pill is drawn; glides towards holdIndex. */
    var holdPos = 0f
    var lastX = downX
    var accum = 0f
    var dragging = false
    /** Space held first: the languages to slide between instead of moving the cursor. */
    var rail: Rail? = null
    var hold: List<HoldOption>? = null
    var holdIndex = 0
    /** Already typed (or cancelled); ignore the rest of this finger's movement. */
    var done = false
    /** Finger positions while it might be a swipe across the letters. */
    var path: ArrayList<GlideDecoder.Pt>? = null
    /** Characters selected by dragging backspace. */
    var selected = 0
    var gliding = false
}

/** The picked languages above a held space bar. Letting go picks [index]; [startX] is where the slide began. */
internal class Rail(val names: List<String>, val ready: List<Boolean>, val start: Int, val startX: Float) {
    val at = SystemClock.uptimeMillis()
    var index = start
    /** Where the pill is drawn; glides towards [index]. */
    var pos = start.toFloat()
}

/**
 * A finger on the resize frame, pulling some of its [edges], or moving the keyboard when there are none. What it
 * started from is kept, so the edge stays under the finger.
 */
internal class BoxDrag(
    val edges: Int, val x: Float, val y: Float, val place: RectF, val left: Float, val right: Float,
    val keyHeight: Float, val lift: Float, val gap: Float, val mode: String
) {
    var pinch = 0f
    /** A floating keyboard pushed past the bottom of the screen docks when let go. */
    var docking = false
}
