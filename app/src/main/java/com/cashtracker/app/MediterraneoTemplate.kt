package com.cashtracker.app

/** A4 coordinates in millimetres measured from the owner-approved sample. */
internal object MediterraneoTemplate {
    const val CONTENT_SHIFT_Y = -5.85f
    const val ROWS = 20
    const val TOP = 81.6f
    const val HEADER = 12.0f
    const val ROW_HEIGHT = 7.89f
    const val BOTTOM = TOP + HEADER + ROWS * ROW_HEIGHT
    fun columns() = floatArrayOf(14.9f,68.1f,93.5f,118.6f,144.1f,184.2f,194.4f)
}
