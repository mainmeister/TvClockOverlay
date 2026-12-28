package com.mainmeister.tvclock

import android.content.Context
import android.view.Gravity

enum class PositionKey {
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,
    CENTER
}

class ClockPrefs(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var overlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_OVERLAY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, value).apply()

    var autoStartOnBoot: Boolean
        get() = prefs.getBoolean(KEY_AUTO_START, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_START, value).apply()

    var apiEnabled: Boolean
        get() = prefs.getBoolean(KEY_API_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_API_ENABLED, value).apply()

    var posTop: Boolean
        get() = prefs.getBoolean(KEY_POS_TOP, false)
        set(value) = prefs.edit().putBoolean(KEY_POS_TOP, value).apply()

    var posBottom: Boolean
        get() = prefs.getBoolean(KEY_POS_BOTTOM, false)
        set(value) = prefs.edit().putBoolean(KEY_POS_BOTTOM, value).apply()

    var posLeft: Boolean
        get() = prefs.getBoolean(KEY_POS_LEFT, false)
        set(value) = prefs.edit().putBoolean(KEY_POS_LEFT, value).apply()

    var posRight: Boolean
        get() = prefs.getBoolean(KEY_POS_RIGHT, false)
        set(value) = prefs.edit().putBoolean(KEY_POS_RIGHT, value).apply()

    var posCenter: Boolean
        get() = prefs.getBoolean(KEY_POS_CENTER, true)
        set(value) = prefs.edit().putBoolean(KEY_POS_CENTER, value).apply()

    var fontSizeSp: Int
        get() = prefs.getInt(KEY_FONT_SIZE, 36).coerceIn(16, 96)
        set(value) = prefs.edit().putInt(KEY_FONT_SIZE, value.coerceIn(16, 96)).apply()

    var textColor: Int
        get() = prefs.getInt(KEY_TEXT_COLOR, 0xFFFFFFFF.toInt())
        set(value) = prefs.edit().putInt(KEY_TEXT_COLOR, value).apply()

    var opacityPercent: Int
        get() = prefs.getInt(KEY_OPACITY, 85).coerceIn(15, 100)
        set(value) = prefs.edit().putInt(KEY_OPACITY, value.coerceIn(15, 100)).apply()

    var dropShadow: Boolean
        get() = prefs.getBoolean(KEY_DROP_SHADOW, true)
        set(value) = prefs.edit().putBoolean(KEY_DROP_SHADOW, value).apply()

    var marginDp: Int
        get() = prefs.getInt(KEY_MARGIN_DP, 24).coerceIn(0, 96)
        set(value) = prefs.edit().putInt(KEY_MARGIN_DP, value.coerceIn(0, 96)).apply()

    fun togglePosition(which: PositionKey) {
        var top = posTop
        var bottom = posBottom
        var left = posLeft
        var right = posRight
        var center = posCenter

        when (which) {
            PositionKey.TOP -> {
                top = !top
                if (top) bottom = false
            }
            PositionKey.BOTTOM -> {
                bottom = !bottom
                if (bottom) top = false
            }
            PositionKey.LEFT -> {
                left = !left
                if (left) right = false
            }
            PositionKey.RIGHT -> {
                right = !right
                if (right) left = false
            }
            PositionKey.CENTER -> {
                center = !center
                // If both axes are already pinned to edges and user selects Center, reset to pure Center.
                if (center && (top || bottom) && (left || right)) {
                    top = false
                    bottom = false
                    left = false
                    right = false
                }
            }
        }

        // Choosing both a vertical and horizontal edge implies a corner, so clear Center.
        if ((top || bottom) && (left || right)) {
            center = false
        }

        // Never leave all selectors off; fall back to Center (the default).
        if (!top && !bottom && !left && !right && !center) {
            center = true
        }

        prefs.edit()
            .putBoolean(KEY_POS_TOP, top)
            .putBoolean(KEY_POS_BOTTOM, bottom)
            .putBoolean(KEY_POS_LEFT, left)
            .putBoolean(KEY_POS_RIGHT, right)
            .putBoolean(KEY_POS_CENTER, center)
            .apply()
    }

    fun computeGravity(): Int {
        val vertical = when {
            posTop -> Gravity.TOP
            posBottom -> Gravity.BOTTOM
            else -> Gravity.CENTER_VERTICAL
        }
        val horizontal = when {
            posLeft -> Gravity.LEFT
            posRight -> Gravity.RIGHT
            else -> Gravity.CENTER_HORIZONTAL
        }
        return vertical or horizontal
    }

    fun positionLabel(): String {
        val vertical = when {
            posTop -> "Top"
            posBottom -> "Bottom"
            else -> "Center"
        }
        val horizontal = when {
            posLeft -> "Left"
            posRight -> "Right"
            else -> "Center"
        }
        return if (vertical == "Center" && horizontal == "Center") {
            "Center"
        } else {
            "$vertical-$horizontal"
        }
    }

    companion object {
        const val API_PORT = 8766
        private const val PREFS_NAME = "tv_clock_prefs"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_AUTO_START = "auto_start_on_boot"
        private const val KEY_API_ENABLED = "api_enabled"
        private const val KEY_POS_TOP = "pos_top"
        private const val KEY_POS_BOTTOM = "pos_bottom"
        private const val KEY_POS_LEFT = "pos_left"
        private const val KEY_POS_RIGHT = "pos_right"
        private const val KEY_POS_CENTER = "pos_center"
        private const val KEY_FONT_SIZE = "font_size_sp"
        private const val KEY_TEXT_COLOR = "text_color"
        private const val KEY_OPACITY = "opacity_percent"
        private const val KEY_DROP_SHADOW = "drop_shadow"
        private const val KEY_MARGIN_DP = "margin_dp"
    }
}
