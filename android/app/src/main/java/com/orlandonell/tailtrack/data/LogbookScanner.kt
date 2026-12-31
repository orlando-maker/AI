package com.orlandonell.tailtrack.data

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import kotlin.math.abs

/**
 * On-device OCR for paper logbook pages with ML Kit text recognition: no cloud service or API key. Detected
 * lines are regrouped into table rows by vertical position so a logbook line stays one line.
 */
object LogbookScanner {
    private data class Fragment(val text: String, val midY: Float, val minX: Float)

    suspend fun recognizeRows(bitmap: Bitmap): List<String> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
            val h = bitmap.height.toFloat()
            val w = bitmap.width.toFloat()
            val fragments = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                Fragment(line.text, box.exactCenterY() / h, box.left / w)
            }
            val sorted = fragments.sortedBy { it.midY }
            val rows = ArrayList<MutableList<Fragment>>()
            for (f in sorted) {
                val last = rows.lastOrNull()
                if (last != null && abs(last.first().midY - f.midY) < 0.012f) last += f else rows += mutableListOf(f)
            }
            return rows.map { row -> row.sortedBy { it.minX }.joinToString("  ") { it.text } }
        } finally { recognizer.close() }
    }
}
