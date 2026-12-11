package uz.gita.rustam.facedetection

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import uz.gita.rustam.facedetection.databinding.ActivityDetailBinding
import java.io.File

class DetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetailBinding
    private var bitmap: Bitmap? = null
    private var imagePath: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH) ?: ""
        val faceCount = intent.getIntExtra(EXTRA_FACE_COUNT, 0)
        val timeMs = intent.getLongExtra(EXTRA_TIME_MS, 0L)
        val avgConf = intent.getIntExtra(EXTRA_AVG_CONF, 0)

        if (imagePath.isNotEmpty() && File(imagePath).exists()) {
            bitmap = BitmapFactory.decodeFile(imagePath)
            binding.ivFullImage.setImageBitmap(bitmap)
        }

        binding.tvDetailFaces.text = faceCount.toString()
        binding.tvDetailTime.text = "$timeMs ms"
        binding.tvDetailAvgConf.text = "$avgConf%"

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { bitmap?.let { saveToGallery(it) } }
        binding.btnShare.setOnClickListener { shareImage() }
    }

    private fun saveToGallery(bmp: Bitmap) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "FaceScan_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/FaceScanAI")
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            Toast.makeText(this, "Galereyaga saqlandi", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareImage() {
        val file = File(imagePath)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Natijani ulashish"))
    }

    companion object {
        const val EXTRA_IMAGE_PATH = "extra_image_path"
        const val EXTRA_FACE_COUNT = "extra_face_count"
        const val EXTRA_TIME_MS = "extra_time_ms"
        const val EXTRA_AVG_CONF = "extra_avg_conf"
    }
}
