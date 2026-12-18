package com.poco.dynamicisland.data

import android.content.Context
import android.content.SharedPreferences

data class IslandConfig(
    val offsetX: Int = DEFAULT_OFFSET_X,
    val offsetY: Int = DEFAULT_OFFSET_Y,
    val widthDp: Int = DEFAULT_WIDTH_DP,
    val heightDp: Int = DEFAULT_HEIGHT_DP
) {
    companion object {
        const val DEFAULT_OFFSET_X = 0
        const val DEFAULT_OFFSET_Y = 12
        const val DEFAULT_WIDTH_DP = 176
        const val DEFAULT_HEIGHT_DP = 34
    }
}

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getConfig(): IslandConfig {
        return IslandConfig(
            offsetX = prefs.getInt(KEY_OFFSET_X, IslandConfig.DEFAULT_OFFSET_X),
            offsetY = prefs.getInt(KEY_OFFSET_Y, IslandConfig.DEFAULT_OFFSET_Y),
            widthDp = prefs.getInt(KEY_WIDTH_DP, IslandConfig.DEFAULT_WIDTH_DP),
            heightDp = prefs.getInt(KEY_HEIGHT_DP, IslandConfig.DEFAULT_HEIGHT_DP)
        )
    }

    fun setOffsetX(value: Int) {
        prefs.edit().putInt(KEY_OFFSET_X, value).apply()
    }

    fun setOffsetY(value: Int) {
        prefs.edit().putInt(KEY_OFFSET_Y, value).apply()
    }

    fun setWidthDp(value: Int) {
        prefs.edit().putInt(KEY_WIDTH_DP, value).apply()
    }

    fun setHeightDp(value: Int) {
        prefs.edit().putInt(KEY_HEIGHT_DP, value).apply()
    }

    fun resetDefaults() {
        prefs.edit()
            .putInt(KEY_OFFSET_X, IslandConfig.DEFAULT_OFFSET_X)
            .putInt(KEY_OFFSET_Y, IslandConfig.DEFAULT_OFFSET_Y)
            .putInt(KEY_WIDTH_DP, IslandConfig.DEFAULT_WIDTH_DP)
            .putInt(KEY_HEIGHT_DP, IslandConfig.DEFAULT_HEIGHT_DP)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "dynamic_island_prefs"
        private const val KEY_OFFSET_X = "offset_x"
        private const val KEY_OFFSET_Y = "offset_y"
        private const val KEY_WIDTH_DP = "width_dp"
        private const val KEY_HEIGHT_DP = "height_dp"
    }
}
