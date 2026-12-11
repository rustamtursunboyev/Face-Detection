package uz.gita.rustam.facedetection

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ScanRecord(
    val id: String,
    val timestamp: Long,
    val faceCount: Int,
    val inferenceMs: Long,
    val avgConfidence: Int,
    val imagePath: String
)

class ScanHistoryRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("facescan_history", Context.MODE_PRIVATE)
    private val dir: File
        get() = File(context.filesDir, "scan_history").apply { if (!exists()) mkdirs() }

    fun saveScan(bitmap: Bitmap, faces: List<Face>, inferenceMs: Long): ScanRecord {
        val id = System.currentTimeMillis().toString()
        val file = File(dir, "scan_$id.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }

        val avgConf = if (faces.isEmpty()) 0 else ((faces.map { it.score }.average()) * 100).toInt()
        val record = ScanRecord(
            id = id,
            timestamp = System.currentTimeMillis(),
            faceCount = faces.size,
            inferenceMs = inferenceMs,
            avgConfidence = avgConf,
            imagePath = file.absolutePath
        )

        val list = getAll().toMutableList()
        list.add(0, record)
        persist(list.take(30))
        return record
    }

    fun getAll(): List<ScanRecord> {
        val raw = prefs.getString(KEY_LIST, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val result = mutableListOf<ScanRecord>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val path = obj.getString("imagePath")
            if (File(path).exists()) {
                result.add(
                    ScanRecord(
                        id = obj.getString("id"),
                        timestamp = obj.getLong("timestamp"),
                        faceCount = obj.getInt("faceCount"),
                        inferenceMs = obj.getLong("inferenceMs"),
                        avgConfidence = obj.getInt("avgConfidence"),
                        imagePath = path
                    )
                )
            }
        }
        return result
    }

    fun delete(id: String) {
        val list = getAll().toMutableList()
        val target = list.find { it.id == id }
        if (target != null) {
            File(target.imagePath).delete()
            list.remove(target)
            persist(list)
        }
    }

    fun clearAll() {
        dir.listFiles()?.forEach { it.delete() }
        prefs.edit().remove(KEY_LIST).apply()
    }

    private fun persist(list: List<ScanRecord>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("timestamp", r.timestamp)
                put("faceCount", r.faceCount)
                put("inferenceMs", r.inferenceMs)
                put("avgConfidence", r.avgConfidence)
                put("imagePath", r.imagePath)
            })
        }
        prefs.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    companion object {
        private const val KEY_LIST = "records"
    }
}
