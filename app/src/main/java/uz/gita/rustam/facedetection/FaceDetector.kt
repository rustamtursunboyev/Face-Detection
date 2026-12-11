package uz.gita.rustam.facedetection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Face(val box: RectF, val score: Float)

class FaceDetector(context: Context, modelName: String = "face_detector.tflite") : AutoCloseable {

    private val interpreter: Interpreter
    private val inputSize: Int
    private val channelsFirstInput: Boolean
    private val outShape: IntArray

    init {
        val bytes = context.assets.open(modelName).use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        buffer.put(bytes)
        buffer.rewind()

        interpreter = Interpreter(buffer, Interpreter.Options().setNumThreads(4))

        val inShape = interpreter.getInputTensor(0).shape()   // [1,3,640,640] yoki [1,640,640,3]
        outShape = interpreter.getOutputTensor(0).shape()
        Log.d(TAG, "input=${inShape.toList()} output=${outShape.toList()}")

        require(inShape.size == 4 && (inShape[1] == 3 || inShape[3] == 3)) {
            "Kutilmagan kirish shakli: ${inShape.toList()}"
        }
        channelsFirstInput = inShape[1] == 3
        inputSize = if (channelsFirstInput) inShape[2] else inShape[1]
    }

    fun detect(bitmap: Bitmap, confThreshold: Float = 0.25f, iouThreshold: Float = 0.5f): List<Face> {
        val w = bitmap.width
        val h = bitmap.height

        // 1) Letterbox: nisbatni saqlab kichraytirib, qolgan joyni kulrang bilan to'ldiramiz
        val scale = min(inputSize.toFloat() / w, inputSize.toFloat() / h)
        val newW = (w * scale).roundToInt()
        val newH = (h * scale).roundToInt()
        val padX = (inputSize - newW) / 2f
        val padY = (inputSize - newH) / 2f

        val letterbox = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(letterbox)
        canvas.drawColor(Color.rgb(114, 114, 114))
        canvas.drawBitmap(
            bitmap, null,
            RectF(padX, padY, padX + newW, padY + newH),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )

        // 2) Piksellarni 0..1 oralig'iga o'tkazib, RGB tartibda yozamiz
        val pixels = IntArray(inputSize * inputSize)
        letterbox.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        letterbox.recycle()
        val plane = inputSize * inputSize
        val input = ByteBuffer.allocateDirect(4 * plane * 3).order(ByteOrder.nativeOrder())
        if (channelsFirstInput) {
            // [1,3,H,W]: avval hamma R, keyin hamma G, keyin hamma B
            val data = FloatArray(plane * 3)
            for (i in 0 until plane) {
                val p = pixels[i]
                data[i] = ((p shr 16) and 0xFF) / 255f
                data[plane + i] = ((p shr 8) and 0xFF) / 255f
                data[2 * plane + i] = (p and 0xFF) / 255f
            }
            input.asFloatBuffer().put(data)
        } else {
            // [1,H,W,3]: har piksel uchun R,G,B
            for (p in pixels) {
                input.putFloat(((p shr 16) and 0xFF) / 255f)
                input.putFloat(((p shr 8) and 0xFF) / 255f)
                input.putFloat((p and 0xFF) / 255f)
            }
        }
        input.rewind()

        // 3) Modelni ishga tushirish
        val out = Array(1) { Array(outShape[1]) { FloatArray(outShape[2]) } }
        interpreter.run(input, out)

        // 4) Natijani o'qish. [1,5,N] (odatiy) yoki [1,N,5] bo'lishi mumkin
        val channelsFirst = outShape[1] < outShape[2]
        val n = if (channelsFirst) outShape[2] else outShape[1]
        fun v(c: Int, i: Int) = if (channelsFirst) out[0][c][i] else out[0][i][c]

        var maxCx = 0f
        for (i in 0 until n) maxCx = max(maxCx, v(0, i))
        // Koordinatalar 0..1 bo'lsa kirish o'lchamiga ko'paytiramiz, piksel bo'lsa o'zgartirmaymiz
        val k = if (maxCx <= 2f) inputSize.toFloat() else 1f

        val candidates = ArrayList<Face>()
        for (i in 0 until n) {
            val score = v(4, i)
            if (score < confThreshold) continue
            val cx = v(0, i) * k
            val cy = v(1, i) * k
            val bw = v(2, i) * k
            val bh = v(3, i) * k

            // letterbox ni bekor qilib, asl rasm koordinatalariga qaytaramiz
            val x1 = ((cx - bw / 2 - padX) / scale).coerceIn(0f, w.toFloat())
            val y1 = ((cy - bh / 2 - padY) / scale).coerceIn(0f, h.toFloat())
            val x2 = ((cx + bw / 2 - padX) / scale).coerceIn(0f, w.toFloat())
            val y2 = ((cy + bh / 2 - padY) / scale).coerceIn(0f, h.toFloat())
            if (x2 - x1 < 2f || y2 - y1 < 2f) continue
            candidates.add(Face(RectF(x1, y1, x2, y2), score))
        }
        return nms(candidates, iouThreshold)
    }

    private fun nms(faces: List<Face>, iouThreshold: Float): List<Face> {
        val keep = ArrayList<Face>()
        for (f in faces.sortedByDescending { it.score }) {
            if (keep.none { iou(it.box, f.box) > iouThreshold }) keep.add(f)
        }
        return keep
    }

    private fun iou(a: RectF, b: RectF): Float {
        val l = max(a.left, b.left)
        val t = max(a.top, b.top)
        val r = min(a.right, b.right)
        val bt = min(a.bottom, b.bottom)
        val inter = max(0f, r - l) * max(0f, bt - t)
        val union = a.width() * a.height() + b.width() * b.height() - inter
        return if (union <= 0f) 0f else inter / union
    }

    override fun close() = interpreter.close()

    companion object {
        private const val TAG = "FaceDetector"
    }
}