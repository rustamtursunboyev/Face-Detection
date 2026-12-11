package uz.gita.rustam.facedetection

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import uz.gita.rustam.facedetection.databinding.ActivitySettingsBinding
import kotlin.math.roundToInt

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)


        prefs = AppPrefs(this)
        binding.btnBack.setOnClickListener { finish() }

        val confPct = (prefs.confThreshold * 100).roundToInt().coerceIn(15, 90)
        binding.sliderConf.value = confPct.toFloat()
        binding.tvConfVal.text = "$confPct%"
        binding.sliderConf.addOnChangeListener { _, value, _ ->
            val v = value.toInt()
            binding.tvConfVal.text = "$v%"
            prefs.confThreshold = v / 100f
        }

        val iouPct = (prefs.iouThreshold * 100).roundToInt().coerceIn(20, 80)
        binding.sliderIou.value = iouPct.toFloat()
        binding.tvIouVal.text = "$iouPct%"
        binding.sliderIou.addOnChangeListener { _, value, _ ->
            val v = value.toInt()
            binding.tvIouVal.text = "$v%"
            prefs.iouThreshold = v / 100f
        }

        binding.switchLabels.isChecked = prefs.showLabels
        binding.switchLabels.setOnCheckedChangeListener { _, isChecked ->
            prefs.showLabels = isChecked
        }

        when (prefs.boxColorHex) {
            "#79A99A" -> binding.chipSage.isChecked = true
            "#1D4840" -> binding.chipForest.isChecked = true
            else -> binding.chipJade.isChecked = true
        }

        binding.chipGroupColor.setOnCheckedStateChangeListener { _, checkedIds ->
            when (checkedIds.firstOrNull()) {
                binding.chipSage.id -> prefs.boxColorHex = "#79A99A"
                binding.chipForest.id -> prefs.boxColorHex = "#1D4840"
                else -> prefs.boxColorHex = "#39786B"
            }
        }

        binding.tvModelInfo.text = buildString {
            appendLine("• Model fayli: face_detector.tflite")
            appendLine("• Dvigatel: Google LiteRT (TensorFlow Lite)")
            appendLine("• Oqimlar soni: 4 CPU thread")
            append("• Rang palitrasi: Deep Forest & Mint (#10221F — #E7F0E9)")
        }
    }
}
