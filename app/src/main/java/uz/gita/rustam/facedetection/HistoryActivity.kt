package uz.gita.rustam.facedetection

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import uz.gita.rustam.facedetection.databinding.ActivityHistoryBinding
import uz.gita.rustam.facedetection.databinding.ItemHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var repo: ScanHistoryRepository
    private val adapter = HistoryAdapter(
        onClick = { record ->
            startActivity(Intent(this, DetailActivity::class.java).apply {
                putExtra(DetailActivity.EXTRA_IMAGE_PATH, record.imagePath)
                putExtra(DetailActivity.EXTRA_FACE_COUNT, record.faceCount)
                putExtra(DetailActivity.EXTRA_TIME_MS, record.inferenceMs)
                putExtra(DetailActivity.EXTRA_AVG_CONF, record.avgConfidence)
            })
        },
        onDelete = { record ->
            repo.delete(record.id)
            loadHistory()
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)


        repo = ScanHistoryRepository(this)
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnClearAll.setOnClickListener {
            repo.clearAll()
            loadHistory()
        }

        loadHistory()
    }

    private fun loadHistory() {
        val items = repo.getAll()
        adapter.submit(items)
        binding.emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.rvHistory.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        binding.btnClearAll.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }
}

class HistoryAdapter(
    private val onClick: (ScanRecord) -> Unit,
    private val onDelete: (ScanRecord) -> Unit
) : RecyclerView.Adapter<HistoryAdapter.VH>() {

    private val items = mutableListOf<ScanRecord>()
    private val fmt = SimpleDateFormat("dd.MM.yyyy • HH:mm", Locale.getDefault())

    fun submit(list: List<ScanRecord>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    inner class VH(val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.b.tvFaceCount.text =
            if (item.faceCount == 0) "Yuz topilmadi" else "${item.faceCount} ta yuz aniqlandi"
        holder.b.tvMeta.text = "Aniqlik: ${item.avgConfidence}% • ${item.inferenceMs} ms"
        holder.b.tvDate.text = fmt.format(Date(item.timestamp))
        holder.b.ivThumb.setImageBitmap(BitmapFactory.decodeFile(item.imagePath))
        holder.b.root.setOnClickListener { onClick(item) }
        holder.b.btnDeleteItem.setOnClickListener { onDelete(item) }
    }
}
