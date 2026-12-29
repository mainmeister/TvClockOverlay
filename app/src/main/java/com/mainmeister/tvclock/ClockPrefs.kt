package com.mainmeister.tvclock

import android.content.Context
import android.view.Gravity
import java.util.Locale

enum class PositionKey {
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,
    CENTER
}

data class ColorPreset(
    val name: String,
    val argb: Int,
    val hex: String
)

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
        get() = prefs.getInt(KEY_FONT_SIZE, 36).coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
        set(value) = prefs.edit().putInt(KEY_FONT_SIZE, value.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)).apply()

    var textColor: Int
        get() = prefs.getInt(KEY_TEXT_COLOR, 0xFFFFFFFF.toInt())
        set(value) = prefs.edit().putInt(KEY_TEXT_COLOR, value).apply()

    var opacityPercent: Int
        get() = prefs.getInt(KEY_OPACITY, 85).coerceIn(MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT)
        set(value) = prefs.edit().putInt(KEY_OPACITY, value.coerceIn(MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT)).apply()

    var dropShadow: Boolean
        get() = prefs.getBoolean(KEY_DROP_SHADOW, true)
        set(value) = prefs.edit().putBoolean(KEY_DROP_SHADOW, value).apply()

    var marginDp: Int
        get() = prefs.getInt(KEY_MARGIN_DP, 24).coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP)
        set(value) = prefs.edit().putInt(KEY_MARGIN_DP, value.coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP)).apply()

    fun textColorHex(): String {
        return "#%06X".format(Locale.US, textColor and 0x00FFFFFF)
    }

    fun textColorName(): String {
        return COLOR_PRESETS.firstOrNull { it.argb == textColor }?.name ?: "Custom"
    }

    fun setPositionByName(raw: String): Boolean {
        val normalized = raw.trim()
            .lowercase(Locale.US)
            .replace('_', '-')
            .replace(Regex("\\s+"), "-")

        val (top, bottom, left, right, center) = when (normalized) {
            "center" -> PositionTuple(false, false, false, false, true)
            "top", "top-center" -> PositionTuple(true, false, false, false, true)
            "bottom", "bottom-center" -> PositionTuple(false, true, false, false, true)
            "left", "center-left" -> PositionTuple(false, false, true, false, true)
            "right", "center-right" -> PositionTuple(false, false, false, true, true)
            "top-left" -> PositionTuple(true, false, true, false, false)
            "top-right" -> PositionTuple(true, false, false, true, false)
            "bottom-left" -> PositionTuple(false, true, true, false, false)
            "bottom-right" -> PositionTuple(false, true, false, true, false)
            else -> return false
        }

        prefs.edit()
            .putBoolean(KEY_POS_TOP, top)
            .putBoolean(KEY_POS_BOTTOM, bottom)
            .putBoolean(KEY_POS_LEFT, left)
            .putBoolean(KEY_POS_RIGHT, right)
            .putBoolean(KEY_POS_CENTER, center)
            .apply()
        return true
    }

    fun setPositionFlags(
        top: Boolean,
        bottom: Boolean,
        left: Boolean,
        right: Boolean,
        center: Boolean
    ) {
        val normTop = top
        val normBottom = if (normTop) false else bottom
        val normLeft = left
        val normRight = if (normLeft) false else right
        var normCenter = center

        if ((normTop || normBottom) && (normLeft || normRight)) {
            normCenter = false
        }
        if (!normTop && !normBottom && !normLeft && !normRight && !normCenter) {
            normCenter = true
        }

        prefs.edit()
            .putBoolean(KEY_POS_TOP, normTop)
            .putBoolean(KEY_POS_BOTTOM, normBottom)
            .putBoolean(KEY_POS_LEFT, normLeft)
            .putBoolean(KEY_POS_RIGHT, normRight)
            .putBoolean(KEY_POS_CENTER, normCenter)
            .apply()
    }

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

    private data class PositionTuple(
        val top: Boolean,
        val bottom: Boolean,
        val left: Boolean,
        val right: Boolean,
        val center: Boolean
    )

    companion object {
        const val API_PORT = 8766
        const val MIN_FONT_SIZE_SP = 16
        const val MAX_FONT_SIZE_SP = 96
        const val MIN_OPACITY_PERCENT = 15
        const val MAX_OPACITY_PERCENT = 100
        const val MIN_MARGIN_DP = 0
        const val MAX_MARGIN_DP = 96

        val COLOR_PRESETS: List<ColorPreset> = listOf(
            ColorPreset("White", 0xFFFFFFFF.toInt(), "#FFFFFF"),
            ColorPreset("Silver", 0xFFCFD8DC.toInt(), "#CFD8DC"),
            ColorPreset("Amber", 0xFFFFD54F.toInt(), "#FFD54F"),
            ColorPreset("Cyan", 0xFF4FC3F7.toInt(), "#4FC3F7"),
            ColorPreset("Mint", 0xFF81C784.toInt(), "#81C784"),
            ColorPreset("Coral", 0xFFFF8A65.toInt(), "#FF8A65")
        )

        fun parsePositionKey(raw: String): PositionKey? {
            return when (raw.trim().lowercase(Locale.US)) {
                "top" -> PositionKey.TOP
                "bottom" -> PositionKey.BOTTOM
                "left" -> PositionKey.LEFT
                "right" -> PositionKey.RIGHT
                "center" -> PositionKey.CENTER
                else -> null
            }
        }

        fun parseColor(raw: String): Int? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            COLOR_PRESETS.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.let {
                return it.argb
            }

            val hex = trimmed.removePrefix("#")
            if (hex.length != 6 && hex.length != 8) return null
            val parsed = hex.toLongOrNull(16) ?: return null
            return if (hex.length == 6) {
                (0xFF000000L or parsed).toInt()
            } else {
                parsed.toInt()
            }
        }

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
