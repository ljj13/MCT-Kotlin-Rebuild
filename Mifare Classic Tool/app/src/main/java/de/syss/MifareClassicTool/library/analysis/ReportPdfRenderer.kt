package de.syss.MifareClassicTool.library.analysis

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * 纯本地 PDF 渲染（Android PdfDocument，A4 纵向，支持中文换行、分页与表格）。
 * 不依赖 WebView、在线字体或任何外部服务。
 */
object ReportPdfRenderer {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 38f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN * 2

    private const val COLOR_TEXT = 0xFF182033.toInt()
    private const val COLOR_MUTED = 0xFF5D667A.toInt()
    private const val COLOR_ACCENT = 0xFF2457C5.toInt()
    private const val COLOR_LINE = 0xFFD5DCEA.toInt()
    private const val COLOR_HEADER_BG = 0xFFEAF0FC.toInt()

    private class Flow(private val document: PdfDocument) {
        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var pageCount: Int = 0
        var y: Float = MARGIN
            private set
        private val bottom: Float = PAGE_HEIGHT - 44f

        private fun finishCurrent() {
            val p = page ?: return
            val c = p.canvas
            val footerPaint = paint(7.5f, COLOR_MUTED)
            c.drawLine(MARGIN, PAGE_HEIGHT - 36f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 36f, paint(0.5f, COLOR_LINE))
            val notice = ReportSanitizer.text(ReportCenter.CONFIDENTIALITY_NOTICE)
            var text = notice
            while (footerPaint.measureText(text) > CONTENT_WIDTH - 56f && text.length > 8) {
                text = text.dropLast(2)
            }
            c.drawText(text, MARGIN, PAGE_HEIGHT - 24f, footerPaint)
            val pageText = "第 $pageCount 页"
            c.drawText(pageText, PAGE_WIDTH - MARGIN - footerPaint.measureText(pageText), PAGE_HEIGHT - 24f, footerPaint)
            document.finishPage(p)
            page = null
            canvas = null
        }

        private fun newPage() {
            finishCurrent()
            val p = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageCount + 1).create()
            )
            pageCount++
            page = p
            canvas = p.canvas
            y = MARGIN
            // 页眉强调线
            val line = paint(0.8f, COLOR_LINE)
            p.canvas.drawLine(MARGIN, MARGIN + 4f, PAGE_WIDTH - MARGIN, MARGIN + 4f, line)
            y = MARGIN + 14f
        }

        fun ensure(height: Float) {
            if (canvas == null || y + height > bottom) newPage()
        }

        fun paint(size: Float, color: Int, bold: Boolean = false): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
            letterSpacing = 0f
        }

        fun wrappedLines(text: String, paint: Paint, width: Float): List<String> {
            val out = ArrayList<String>()
            for (rawLine in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
                if (rawLine.isEmpty()) {
                    out += ""
                    continue
                }
                var remaining = rawLine
                while (remaining.isNotEmpty()) {
                    val count = paint.breakText(remaining, true, width, null).coerceAtLeast(1)
                    out += remaining.substring(0, count)
                    remaining = remaining.substring(count)
                }
            }
            return out.ifEmpty { listOf("") }
        }

        fun drawTextBlock(text: String, paint: Paint, width: Float, lineHeight: Float, x: Float = MARGIN, colorOverride: Int? = null) {
            if (colorOverride != null) paint.color = colorOverride
            for (line in wrappedLines(text, paint, width)) {
                ensure(lineHeight)
                if (line.isNotEmpty()) canvas!!.drawText(line, x, y + paint.textSize, paint)
                y += lineHeight
            }
        }

        fun gap(size: Float) {
            y += size
        }

        fun advance(size: Float) {
            y += size
        }

        fun canvasDrawRect(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
            canvas?.drawRect(left, top, right, bottom, paint(0f, color))
        }

        fun canvasDrawText(text: String, x: Float, baseline: Float, paint: Paint) {
            canvas?.drawText(text, x, baseline, paint)
        }

        fun drawSectionHeading(title: String) {
            ensure(34f)
            y += 8f
            val heading = paint(13.5f, COLOR_ACCENT, bold = true)
            canvas!!.drawText(ReportSanitizer.text(title), MARGIN, y + 14f, heading)
            y += 20f
            canvas!!.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, paint(1f, COLOR_ACCENT))
            y += 8f
        }

        fun drawFields(fields: List<ReportField>) {
            if (fields.isEmpty()) return
            val labelWidth = 150f
            val valueWidth = CONTENT_WIDTH - labelWidth
            val labelPaint = paint(10f, COLOR_MUTED, bold = true)
            val valuePaint = paint(10f, COLOR_TEXT)
            for (field in fields) {
                val label = ReportSanitizer.text(field.label)
                val value = ReportSanitizer.text(field.value)
                val valueLines = wrappedLines(value, valuePaint, valueWidth - 14f)
                val labelLines = wrappedLines(label, labelPaint, labelWidth - 12f)
                val lines = maxOf(valueLines.size, labelLines.size, 1)
                val rowHeight = lines * 15f + 10f
                // 保持一行字段在同一页
                ensure(rowHeight)
                val top = y
                val bg = paint(0f, 0xFFF5F7FB.toInt())
                canvas!!.drawRect(MARGIN, top, MARGIN + labelWidth, top + rowHeight, bg)
                var ty = top + 5f + labelPaint.textSize
                labelLines.forEach {
                    canvas!!.drawText(it, MARGIN + 6f, ty, labelPaint)
                    ty += 15f
                }
                ty = top + 5f + valuePaint.textSize
                valueLines.forEach {
                    canvas!!.drawText(it, MARGIN + labelWidth + 7f, ty, valuePaint)
                    ty += 15f
                }
                val stroke = paint(0.6f, COLOR_LINE)
                canvas!!.drawLine(MARGIN, top + rowHeight, PAGE_WIDTH - MARGIN, top + rowHeight, stroke)
                y = top + rowHeight
            }
            y += 4f
        }

        fun drawTable(table: ReportTable) {
            if (table.headers.isEmpty()) return
            val weights = FloatArray(table.headers.size) { i ->
                when (table.headers.size) {
                    4 -> when (i) { 0 -> 0.18f; 1 -> 0.17f; 2 -> 0.17f; else -> 0.48f }
                    5 -> when (i) { 0 -> 0.28f; 1 -> 0.25f; 2 -> 0.15f; 3 -> 0.18f; else -> 0.14f }
                    6 -> when (i) { 0 -> 0.10f; 1 -> 0.14f; 2 -> 0.18f; 3 -> 0.18f; 4 -> 0.18f; else -> 0.22f }
                    7 -> when (i) { 0 -> 0.09f; 1 -> 0.16f; 2 -> 0.12f; 3 -> 0.12f; 4 -> 0.12f; 5 -> 0.15f; else -> 0.24f }
                    3 -> when (i) { 0 -> 0.22f; 1 -> 0.25f; else -> 0.53f }
                    else -> 1f / table.headers.size
                }
            }
            val sum = weights.sum()
            val widths = FloatArray(weights.size) { CONTENT_WIDTH * weights[it] / sum }
            val headerPaint = paint(9.2f, COLOR_TEXT, bold = true)
            val cellPaint = paint(9f, COLOR_TEXT)
            val rowPad = 4.5f
            val lineHeight = 13f

            fun drawRow(cells: List<String>, header: Boolean) {
                val p = if (header) headerPaint else cellPaint
                val wrapped = cells.mapIndexed { i, cell ->
                    wrappedLines(ReportSanitizer.text(cell), p, (widths.getOrElse(i) { 60f }) - 10f)
                }
                val maxLines = wrapped.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                val height = maxLines * lineHeight + rowPad * 2
                // 表头与第一行尽量保持同页
                ensure(height)
                val top = y
                var x = MARGIN
                val rect = RectF()
                if (header) {
                    canvas!!.drawRect(MARGIN, top, MARGIN + CONTENT_WIDTH, top + height, paint(0f, COLOR_HEADER_BG))
                }
                for (i in cells.indices) {
                    val w = widths.getOrElse(i) { 60f }
                    rect.set(x, top, x + w, top + height)
                    canvas!!.drawRect(rect, paint(0.5f, COLOR_LINE))
                    var ty = top + rowPad + p.textSize
                    wrapped[i].forEach { line ->
                        if (line.isNotEmpty()) canvas!!.drawText(line, x + 5f, ty, p)
                        ty += lineHeight
                    }
                    x += w
                }
                y = top + height
            }

            // 表头允许在新页重复（仅当现有页面容纳不下表头+至少一行时）
            if (y + 80f > bottom) {
                newPage()
            }
            drawRow(table.headers, true)
            table.rows.forEach { row ->
                val normalized = List(table.headers.size) { i -> row.getOrElse(i) { "" } }
                drawRow(normalized, false)
            }
            y += 5f
        }

        fun finish(): ByteArray {
            finishCurrent()
            val out = ByteArrayOutputStream()
            document.writeTo(out)
            return out.toByteArray()
        }
    }

    fun render(doc: ReportDocument): ByteArray {
        val pdf = PdfDocument()
        try {
            val flow = Flow(pdf)
            // 标题区
            val titlePaint = flow.paint(21f, COLOR_TEXT, bold = true)
            flow.drawTextBlock(ReportSanitizer.text(doc.title), titlePaint, CONTENT_WIDTH, 27f)
            flow.gap(3f)
            val metaPaint = flow.paint(9.5f, COLOR_MUTED)
            flow.drawTextBlock("对象：${ReportSanitizer.subject(doc.subject)}", metaPaint, CONTENT_WIDTH, 14f)
            flow.drawTextBlock("生成时间：${ReportCenter.displayTimestamp(doc.generatedAt)}", metaPaint, CONTENT_WIDTH, 14f)
            flow.gap(4f)
            // 脱敏提示框
            val notice = ReportSanitizer.text(doc.confidentialityNotice)
            val noticePaint = flow.paint(8.6f, COLOR_ACCENT)
            val lines = flow.wrappedLines(notice, noticePaint, CONTENT_WIDTH - 16f)
            val boxHeight = lines.size * 12.5f + 12f
            flow.ensure(boxHeight)
            val top = flow.y
            flow.canvasDrawRect(MARGIN, top, PAGE_WIDTH - MARGIN, top + boxHeight, 0xFFEAF0FC.toInt())
            var ty = top + 6f + noticePaint.textSize
            lines.forEach {
                flow.canvasDrawText(it, MARGIN + 8f, ty, noticePaint)
                ty += 12.5f
            }
            flow.advance(boxHeight + 4f)
            doc.sections.forEach { section ->
                flow.drawSectionHeading(section.title)
                flow.drawFields(section.fields)
                section.paragraphs.forEach { paragraph ->
                    val p = flow.paint(10f, COLOR_TEXT)
                    flow.drawTextBlock(paragraph, p, CONTENT_WIDTH, 15.5f)
                    flow.gap(3f)
                }
                section.table?.let { flow.drawTable(it) }
            }
            return flow.finish()
        } finally {
            pdf.close()
        }
    }
}
