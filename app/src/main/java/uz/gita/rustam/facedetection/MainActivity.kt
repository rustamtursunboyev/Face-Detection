package uz.gita.rustam.facedetection

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import uz.gita.rustam.facedetection.databinding.ActivityMainBinding
import uz.gita.rustam.facedetection.databinding.ItemFaceBinding
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPrefs
    private lateinit var historyRepo: ScanHistoryRepository

    private val executor = Executors.newSingleThreadExecutor()
    private var detector: FaceDetector? = null
    private var selectedBitmap: Bitmap? = null
    private var lastResultBitmap: Bitmap? = null
    private var lastFaces: List<Face> = emptyList()
    private var lastMs: Long = 0L
    private var cameraImageUri: Uri? = null

    private val pickImage =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) onImagePicked(uri)
        }

    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val uri = cameraImageUri
            if (success && uri != null) onImagePicked(uri)
        }

    private val requestCameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) launchCamera()
            else Toast.makeText(this, "Kamera ruxsati berilmadi", Toast.LENGTH_SHORT).show()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPrefs(this)
        historyRepo = ScanHistoryRepository(this)


        setupThresholdSlider()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        val pct = (prefs.confThreshold * 100).roundToInt().coerceIn(15, 90)
        binding.sliderThreshold.value = pct.toFloat()
        binding.tvThresholdValue.text = "$pct%"
    }

    private fun setupThresholdSlider() {
        val initial = (prefs.confThreshold * 100).roundToInt().coerceIn(15, 90)
        binding.sliderThreshold.value = initial.toFloat()
        binding.tvThresholdValue.text = "$initial%"

        binding.sliderThreshold.addOnChangeListener { _, value, _ ->
            val pct = value.toInt()
            binding.tvThresholdValue.text = "$pct%"
            prefs.confThreshold = pct / 100f
        }
    }

    private fun setupListeners() {
        val pick = View.OnClickListener {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnPick.setOnClickListener(pick)
        binding.originalCard.setOnClickListener(pick)

        binding.btnCamera.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                launchCamera()
            } else {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            }
        }

        binding.btnRun.setOnClickListener { runDetection() }

        binding.btnHistory.setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnSaveResult.setOnClickListener {
            lastResultBitmap?.let { saveBitmapToGallery(it) }
        }

        binding.btnShareResult.setOnClickListener {
            lastResultBitmap?.let { shareBitmap(it) }
        }

        binding.resultCard.setOnClickListener {
            val resBmp = lastResultBitmap ?: return@setOnClickListener
            val file = saveTempImage(resBmp)
            val avgConf = if (lastFaces.isEmpty()) 0 else ((lastFaces.map { it.score }.average()) * 100).toInt()
            startActivity(Intent(this, DetailActivity::class.java).apply {
                putExtra(DetailActivity.EXTRA_IMAGE_PATH, file.absolutePath)
                putExtra(DetailActivity.EXTRA_FACE_COUNT, lastFaces.size)
                putExtra(DetailActivity.EXTRA_TIME_MS, lastMs)
                putExtra(DetailActivity.EXTRA_AVG_CONF, avgConf)
            })
        }
    }

    private fun launchCamera() {
        val cacheDir = File(cacheDir, "images").apply { if (!exists()) mkdirs() }
        val photoFile = File(cacheDir, "camera_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", photoFile)
        cameraImageUri = uri
        takePicture.launch(uri)
    }

    private fun onImagePicked(uri: Uri) {
        try {
            val bmp = decodeBitmap(uri)
            selectedBitmap = bmp
            lastResultBitmap = null
            binding.originalImage.setImageBitmap(bmp)
            binding.originalPlaceholder.visibility = View.GONE

            binding.resultImage.setImageDrawable(null)
            binding.resultPlaceholder.visibility = View.VISIBLE
            binding.resultPlaceholder.text = "Natija shu yerda ko'rinadi"
            binding.summaryCard.visibility = View.GONE
            binding.resultActions.visibility = View.GONE
            binding.btnFullscreenHint.visibility = View.GONE
            binding.btnRun.isEnabled = true
        } catch (e: Exception) {
            showError("Rasmni ochib bo'lmadi: ${e.message}")
        }
    }

    private fun runDetection() {
        val bmp = selectedBitmap ?: return
        setLoading(true)

        val conf = prefs.confThreshold
        val iou = prefs.iouThreshold

        executor.execute {
            try {
                val det = detector ?: FaceDetector(applicationContext).also { detector = it }
                val start = SystemClock.elapsedRealtime()
                val faces = det.detect(bmp, confThreshold = conf, iouThreshold = iou)
                val ms = SystemClock.elapsedRealtime() - start
                val result = drawFaces(bmp, faces)
                historyRepo.saveScan(result, faces, ms)

                runOnUiThread {
                    showResult(bmp, result, faces, ms)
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
        binding.btnRun.text = if (loading) "Aniqlanmoqda..." else "Yuzlarni aniqlash"
        binding.btnPick.isEnabled = !loading
        binding.btnCamera.isEnabled = !loading
        binding.originalCard.isEnabled = !loading
    }

    private fun showResult(original: Bitmap, result: Bitmap, faces: List<Face>, ms: Long) {
        lastResultBitmap = result
        lastFaces = faces
        lastMs = ms

        binding.resultImage.setImageBitmap(result)
        binding.resultPlaceholder.visibility = View.GONE
        binding.summaryCard.visibility = View.VISIBLE
        binding.resultActions.visibility = View.VISIBLE
        binding.btnFullscreenHint.visibility = View.VISIBLE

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
            row.ivFaceCrop.setImageBitmap(cropFace(original, face))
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

    private fun cropFace(src: Bitmap, face: Face): Bitmap {
        val left = face.box.left.toInt().coerceIn(0, src.width - 1)
        val top = face.box.top.toInt().coerceIn(0, src.height - 1)
        val w = face.box.width().toInt().coerceIn(1, src.width - left)
        val h = face.box.height().toInt().coerceIn(1, src.height - top)
        return Bitmap.createBitmap(src, left, top, w, h)
    }

    private fun showError(message: String) {
        binding.resultPlaceholder.visibility = View.VISIBLE
        binding.resultPlaceholder.text = message
    }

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

    private fun drawFaces(src: Bitmap, faces: List<Face>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val stroke = max(3f, max(out.width, out.height) / 250f)
        val boxColor = Color.parseColor(prefs.boxColorHex)
        val showLabels = prefs.showLabels

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = boxColor
            style = Paint.Style.STROKE
            strokeWidth = stroke
        }
        val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = boxColor }
        val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = stroke * 5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val radius = stroke * 2f

        for (f in faces) {
            canvas.drawRoundRect(f.box, radius, radius, boxPaint)
            if (showLabels) {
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
        }
        return out
    }

    private fun saveTempImage(bitmap: Bitmap): File {
        val dir = File(cacheDir, "images").apply { if (!exists()) mkdirs() }
        val file = File(dir, "preview_result.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return file
    }

    private fun saveBitmapToGallery(bitmap: Bitmap) {
        val filename = "FaceScan_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/FaceScanAI")
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            Toast.makeText(this, "Rasm galereyaga saqlandi", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareBitmap(bitmap: Bitmap) {
        val file = saveTempImage(bitmap)
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Natijani ulashish"))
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
