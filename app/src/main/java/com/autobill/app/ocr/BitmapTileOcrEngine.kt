package com.autobill.app.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.abs

object BitmapTileOcrEngine {
    private const val TILE_HEIGHT = 2400
    private const val OVERLAP = 300

    @Suppress("DEPRECATION")
    suspend fun recognizeLines(context: Context, imageUri: Uri): List<OcrLine> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(imageUri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width > 0 && height > 0) { "无法读取截图尺寸" }

        var sample = 1
        while (width > 1440 * sample) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val tileHeight = if (height > 3200) TILE_HEIGHT * sample else height
        val lines = mutableListOf<OcrLine>()

        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).use { recognizer ->
            resolver.openInputStream(imageUri)!!.use { stream ->
                val decoder = BitmapRegionDecoder.newInstance(stream, false)!!
                try {
                    var top = 0
                    while (top < height) {
                        ensureActive()
                        val bottom = minOf(top + tileHeight, height)
                        val region = Rect(0, top, width, bottom)
                        val bitmap = checkNotNull(decoder.decodeRegion(region, options)) { "截图解码失败" }
                        try {
                            // ML Kit 仍在读取位图时，即使调用方取消也要等本块处理结束。
                            val result = withContext(NonCancellable) {
                                recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                            }
                            val previous = lines.filter { it.bottom >= top }
                            for (block in result.textBlocks) {
                                for (line in block.lines) {
                                    val box = line.boundingBox ?: continue
                                    val current = OcrLine(
                                        line.text, box.left * sample, top + box.top * sample,
                                        box.right * sample, top + box.bottom * sample
                                    )
                                    val duplicate = previous.firstOrNull { sameLine(it, current) }
                                    if (duplicate == null) {
                                        lines.add(current)
                                    } else if (current.text.length > duplicate.text.length) {
                                        lines.remove(duplicate)
                                        lines.add(current)
                                    }
                                }
                            }
                        } finally {
                            bitmap.recycle()
                        }
                        if (bottom == height) break
                        top = bottom - OVERLAP * sample
                    }
                } finally {
                    decoder.recycle()
                }
            }
        }
        sortRows(lines)
    }

    private fun sameRow(a: OcrLine, b: OcrLine): Boolean =
        abs(a.top + a.bottom - b.top - b.bottom) <= maxOf(a.bottom - a.top, b.bottom - b.top)

    private fun sameLine(a: OcrLine, b: OcrLine): Boolean {
        if (!sameRow(a, b) || a.right <= b.left || b.right <= a.left) return false
        val x = a.text.filterNot { it.isWhitespace() }
        val y = b.text.filterNot { it.isWhitespace() }
        if (x == y) return true
        val length = maxOf(x.length, y.length)
        if (length < 5 || abs(x.length - y.length) > length / 5) return false
        val prefix = x.commonPrefixWith(y).length
        val suffix = x.drop(prefix).commonSuffixWith(y.drop(prefix)).length
        return (prefix + suffix) * 5 >= length * 4
    }

    private fun sortRows(lines: List<OcrLine>): List<OcrLine> {
        val sorted = lines.sortedBy { it.top + it.bottom }
        return buildList {
            var start = 0
            while (start < sorted.size) {
                var end = start + 1
                while (end < sorted.size && sameRow(sorted[start], sorted[end])) end++
                addAll(sorted.subList(start, end).sortedBy { it.left })
                start = end
            }
        }
    }
}
