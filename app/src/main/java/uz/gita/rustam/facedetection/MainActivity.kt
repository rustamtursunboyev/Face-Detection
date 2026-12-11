package uz.gita.rustam.facedetection

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import uz.gita.rustam.facedetection.databinding.ActivityMainBinding
import uz.gita.rustam.facedetection.databinding.ItemFaceBinding
import java.util.concurrent.Executors
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val executor = Executors.newSingleThreadExecutor()
    private var detector: FaceDetector? = null
    private var selectedBitmap: Bitmap? = null

    private val pickImage =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) onImagePicked(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val pick = View.OnClickListener {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnPick.setOnClickListener(pick)
        binding.originalCard.setOnClickListener(pick)
        binding.btnRun.setOnClickListener { runDetection() }
    }

    private fun onImagePicked(uri: Uri) {
        try {
            val bmp = decodeBitmap(uri)
            selectedBitmap = bmp
            binding.originalImage.setImageBitmap(bmp)
            binding.originalPlaceholder.visibility = View.GONE

            // eski natijani tozalash
            binding.resultImage.setImageDrawable(null)
            binding.resultPlaceholder.visibility = View.VISIBLE
            binding.summaryCard.visibility = View.GONE
            binding.btnRun.isEnabled = true
        } catch (e: Exception) {
            showError("Rasmni ochib bo'lmadi: ${e.message}")
        }
    }

    private fun runDetection() {
        val bmp = selectedBitmap ?: return
        setLoading(true)

        executor.execute {
            try {
                val det = detector ?: FaceDetector(applicationContext).also { detector = it }
                val start = SystemClock.elapsedRealtime()
                val faces = det.detect(bmp)
                val ms = SystemClock.elapsedRealtime() - start
                val result = drawFaces(bmp, faces)

                runOnUiThread {
                    showResult(result, faces, ms)
                    setLoading(false)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    showError("Xato: ${e.message}")
                    setLoading(false)
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progress.visibility = if (loading) View.VISIBLE else View.GONE
        if (loading) binding.resultPlaceholder.visibility = View.GONE
        binding.btnRun.isEnabled = !loading
        binding.btnRun.text = if (loading) "Aniqlanmoqda..." else "Run"
        binding.btnPick.isEnabled = !loading
        binding.originalCard.isEnabled = !loading
    }

    private fun showResult(result: Bitmap, faces: List<Face>, ms: Long) {
        binding.resultImage.setImageBitmap(result)
        binding.resultPlaceholder.visibility = View.GONE
        binding.summaryCard.visibility = View.VISIBLE

        binding.tvCount.text = faces.size.toString()
        binding.tvCountLabel.text = if (faces.isEmpty()) "yuz topilmadi" else "ta yuz topildi"
        binding.chipTime.text = "$ms ms"
        binding.dividerFaces.visibility = if (faces.isEmpty()) View.GONE else View.VISIBLE

        binding.facesList.removeAllViews()
        val sorted = faces.sortedByDescending { it.score }
        sorted.take(MAX_ROWS).forEachIndexed { i, face ->
            val row = ItemFaceBinding.inflate(layoutInflater, binding.facesList, false)
            val pct = (face.score * 100).toInt()
            row.tvName.text = "${i + 1}-yuz"
            row.progressConf.setProgressCompat(pct, true)
            row.tvPercent.text = "$pct%"
            binding.facesList.addView(row.root)
        }
        if (sorted.size > MAX_ROWS) {
            val dp = resources.displayMetrics.density
            val more = TextView(this).apply {
                text = "... va yana ${sorted.size - MAX_ROWS} ta yuz"
                setPadding(0, (8 * dp).toInt(), 0, 0)
            }
            binding.facesList.addView(more)
        }
    }

    private fun showError(message: String) {
        binding.resultPlaceholder.visibility = View.VISIBLE
        binding.resultPlaceholder.text = message
    }

    /** Rasmni (kerak bo'lsa kichraytirib va burib) ochadi */
    private fun decodeBitmap(uri: Uri, maxSide: Int = 2048): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2

        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Rasm o'qilmadi")

        val orientation = contentResolver.openInputStream(uri)!!.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
        }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        }
        return if (m.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    }

    /** Asl rasm nusxasiga yuzlar ramkasi va foizini chizadi */
    private fun drawFaces(src: Bitmap, faces: List<Face>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val stroke = max(3f, max(out.width, out.height) / 250f)
        val green = Color.parseColor("#22C55E")

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = green
            style = Paint.Style.STROKE
            strokeWidth = stroke
        }
        val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = green }
        val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = stroke * 5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val radius = stroke * 2f

        for (f in faces) {
            canvas.drawRoundRect(f.box, radius, radius, boxPaint)
            val label = "${(f.score * 100).toInt()}%"
            val tw = labelText.measureText(label)
            val th = labelText.textSize
            val top = max(0f, f.box.top - th - stroke * 2)
            canvas.drawRoundRect(
                f.box.left, top, f.box.left + tw + stroke * 3, top + th + stroke * 1.5f,
                radius, radius, labelBg
            )
            canvas.drawText(label, f.box.left + stroke * 1.5f, top + th, labelText)
        }
        return out
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
        detector?.close()
    }

    companion object {
        private const val MAX_ROWS = 20
    }
}