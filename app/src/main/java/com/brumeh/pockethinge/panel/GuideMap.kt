package com.brumeh.pockethinge.panel

/** A saved map's view in the panel: how it is loaded, how far it may move, its kept place. Pure, tested. */
object GuideMap {
    /** Largest side drawn, in pixels: bigger maps are sampled down (GPU texture limit, memory). */
    const val MAX_SIDE = 4096
    /** Zoom, relative to the map fitted in the panel. */
    const val MAX_ZOOM = 8f

    /** The power-of-two sample that brings a [w] × [h] picture within [MAX_SIDE]. */
    fun sample(w: Int, h: Int): Int {
        var s = 1
        while (maxOf(w, h) / s > MAX_SIDE) s *= 2
        return s
    }

    /** The map's size when fitted inside a [boxW] × [boxH] view. */
    fun fit(imgW: Int, imgH: Int, boxW: Float, boxH: Float): Pair<Float, Float> {
        val k = minOf(boxW / imgW, boxH / imgH)
        return imgW * k to imgH * k
    }

    /** A move kept so the zoomed map never leaves a gap it could fill: at most half its overhang each way. */
    fun clamp(offset: Float, fitted: Float, zoom: Float, box: Float): Float {
        val over = ((fitted * zoom - box) / 2).coerceAtLeast(0f)
        return offset.coerceIn(-over, over)
    }

    data class Place(val zoom: Float, val x: Float, val y: Float)

    /** Kept as "zoom,x,y", the offsets as fractions of the view, so a resized view still fits. */
    fun place(s: String): Place? = s.split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 }?.let { Place(it[0].coerceIn(1f, MAX_ZOOM), it[1], it[2]) }

    fun place(p: Place) = "${p.zoom},${p.x},${p.y}"

    /** Steps for − and +: doubling and halving, within 1 (fitted) and [MAX_ZOOM]. */
    fun more(z: Float) = (z * 2).coerceAtMost(MAX_ZOOM)
    fun less(z: Float) = (z / 2).coerceAtLeast(1f)
}
