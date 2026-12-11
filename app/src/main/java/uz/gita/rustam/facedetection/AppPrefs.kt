package uz.gita.rustam.facedetection

import android.content.Context

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("face_detection_prefs", Context.MODE_PRIVATE)

    var confThreshold: Float
        get() = prefs.getFloat(KEY_CONF, 0.25f)
        set(value) = prefs.edit().putFloat(KEY_CONF, value).apply()

    var iouThreshold: Float
        get() = prefs.getFloat(KEY_IOU, 0.50f)
        set(value) = prefs.edit().putFloat(KEY_IOU, value).apply()

    var showLabels: Boolean
        get() = prefs.getBoolean(KEY_SHOW_LABELS, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_LABELS, value).apply()

    var boxColorHex: String
        get() = prefs.getString(KEY_BOX_COLOR, "#39786B") ?: "#39786B"
        set(value) = prefs.edit().putString(KEY_BOX_COLOR, value).apply()

    companion object {
        private const val KEY_CONF = "conf_threshold"
        private const val KEY_IOU = "iou_threshold"
        private const val KEY_SHOW_LABELS = "show_labels"
        private const val KEY_BOX_COLOR = "box_color_hex"
    }
}
