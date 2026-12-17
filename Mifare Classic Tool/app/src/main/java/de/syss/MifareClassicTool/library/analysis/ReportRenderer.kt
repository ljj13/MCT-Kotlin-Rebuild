package de.syss.MifareClassicTool.library.analysis

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * P22.3 统一报告渲染入口。
 *
 * 四种格式都只消费已脱敏的 [ReportDocument]：
 * - 文本预览与 Markdown 导出共用同一模型；
 * - HTML / JSON 为纯字符串本地渲染；
 * - PDF 使用 Android 离屏 Canvas，逐页绘制，不访问网络。
 */
object ReportRenderer {

    fun render(document: ReportDocument, format: ReportFormat): ByteArray = when (format) {
        ReportFormat.MARKDOWN -> ReportCenter.markdown(document).toByteArray(Charsets.UTF_8)
        ReportFormat.HTML -> ReportCenter.html(document).toByteArray(Charsets.UTF_8)
        ReportFormat.JSON -> ReportCenter.json(document).toByteArray(Charsets.UTF_8)
        ReportFormat.PDF ->
            if (androidPdfAvailable()) ReportPdfRenderer.render(document)
            else JvmPdfRenderer.render(document)
    }

    /** 界面上直接展示的纯文本预览（与 Markdown 导出内容一致，不包含隐藏原始数据）。 */
    fun previewText(document: ReportDocument): String = ReportCenter.markdown(document)

    fun mimeType(format: ReportFormat): String = format.mimeType

    fun extension(format: ReportFormat): String = format.extension

    private val safeFileName = Regex("[^A-Za-z0-9._-]")

    /** 报告文件名全部由受控前缀 + UTC 时间戳生成，不含用户输入。 */
    fun safeFileName(document: ReportDocument, format: ReportFormat): String =
        document.fileName(format).replace(safeFileName, "_")

    /**
     * Android 真机/模拟器使用离屏 PdfDocument；纯 JVM 单测环境没有原生 PDF 实现
     * （Build.VERSION.SDK_INT 为 0，PdfDocument.startPage 返回 null），此时改用
     * 同一报告模型生成标准 PDF 1.4，避免导出直接 NPE 或返回空字节。
     */
    private fun androidPdfAvailable(): Boolean = runCatching {
        android.os.Build.VERSION.SDK_INT > 0 && !android.os.Build.FINGERPRINT.isNullOrBlank()
    }.getOrDefault(false)
}

/**
 * 无 Android 运行时的最小 PDF 1.4 输出器。
 *
 * 文本使用预定义中文 CID 字体 STSong-Light（UniGB-UCS2-H）并以 UTF-16BE 十六进制写入
 * 内容流，因此不需要嵌入字体文件；每页 A4、自动分页并带页码。所有文本再次经过
 * [ReportSanitizer]，内容流只包含受控的 PDF 指令与 hex 文本。
 */
private object JvmPdfRenderer {
    private const val PAGE_WIDTH = 595f
    private const val PAGE_HEIGHT = 842f
    private const val MARGIN = 38f
    private const val BOTTOM = 50f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN * 2f

    private data class Rgb(val r: Float, val g: Float, val b: Float)
    private data class PdfLine(
        val text: String,
        val fontSize: Float,
        val baselineY: Float,
        val indent: Float,
        val color: Rgb
    )

    private val TEXT = Rgb(0.094f, 0.125f, 0.2f)
    private val MUTED = Rgb(0.365f, 0.4f, 0.478f)
    private val ACCENT = Rgb(0.141f, 0.341f, 0.773f)
    private val RULE = Rgb(0.835f, 0.863f, 0.918f)
    private val NOTICE_BG = Rgb(0.918f, 0.941f, 0.988f)

    private class Flow {
        val pages = ArrayList<MutableList<PdfLine>>()
        private var y = 0f

        init {
            newPage()
        }

        private fun newPage() {
            pages.add(ArrayList())
            y = PAGE_HEIGHT - MARGIN
        }

        private fun ensure(leading: Float) {
            if (y - leading < BOTTOM) newPage()
        }

        fun gap(height: Float) {
            y -= height
        }

        fun sectionHeading(text: String) {
            gap(7f)
            ensure(30f)
            addWrapped(ReportSanitizer.text(text), 13f, ACCENT, 15f, 0f)
            // 强调下划线
            ensure(8f)
            y -= 4f
            val page = pages.last()
            val lineY = y
            page += PdfLine("__RULE__", 0f, lineY, 0f, RULE)
            y -= 5f
        }

        fun paragraph(text: String, size: Float = 9.6f, color: Rgb = TEXT, leading: Float = 14f) {
            addWrapped(ReportSanitizer.text(text), size, color, leading, 0f)
        }

        fun field(label: String, value: String) {
            val safeLabel = ReportSanitizer.text(label)
            val safeValue = ReportSanitizer.text(value)
            val size = 9.4f
            val leading = 13.5f
            val labelWidth = 132f
            val valueWidth = CONTENT_WIDTH - labelWidth - 8f
            val labelLines = wrap(safeLabel, labelWidth, size)
            val valueLines = wrap(safeValue, valueWidth, size)
            val count = maxOf(labelLines.size, valueLines.size, 1)
            for (i in 0 until count) {
                ensure(leading)
                y -= leading
                pages.last() += PdfLine(labelLines.getOrElse(i) { "" }, size, y, 6f, MUTED)
                pages.last() += PdfLine(
                    valueLines.getOrElse(i) { "" }, size, y, labelWidth + 8f, TEXT
                )
            }
            y -= 4f
        }

        fun table(table: ReportTable) {
            if (table.headers.isEmpty()) return
            addWrapped(
                table.headers.joinToString("  |  ") { ReportSanitizer.text(it) },
                8.4f, MUTED, 12f, 0f
            )
            table.rows.forEach { row ->
                val normalized = List(table.headers.size) { i -> row.getOrElse(i) { "" } }
                addWrapped(
                    normalized.joinToString("  |  ") { ReportSanitizer.text(it) },
                    8.4f, TEXT, 12f, 0f
                )
            }
            gap(3f)
        }

        fun addWrapped(
            text: String,
            size: Float,
            color: Rgb,
            leading: Float,
            indent: Float
        ) {
            val lines = wrap(text, CONTENT_WIDTH - indent, size)
            for (line in lines) {
                ensure(leading)
                y -= leading
                pages.last() += PdfLine(line, size, y, indent, color)
            }
        }

        fun addNotice(text: String) {
            val size = 8.4f
            val leading = 12f
            val lines = wrap(ReportSanitizer.text(text), CONTENT_WIDTH - 16f, size)
            for ((index, line) in lines.withIndex()) {
                ensure(leading)
                y -= leading
                if (index == 0) {
                    // 提示首行上方画一条浅色背景带，保持与 Android 版一致的可读性。
                    pages.last() += PdfLine("__NOTICE_BG__${y.toDouble()}", 0f, y, 0f, NOTICE_BG)
                }
                pages.last() += PdfLine(line, size, y, 8f, ACCENT)
            }
            y -= 6f
        }

        fun addFooter() {
            val total = pages.size
            pages.forEachIndexed { index, page ->
                page += PdfLine(
                    "第 ${index + 1} / $total 页 · 已脱敏 · 仅本地生成",
                    7.5f, 24f, 0f, MUTED
                )
            }
        }
    }

    fun render(doc: ReportDocument): ByteArray {
        val flow = Flow()
        flow.addWrapped(ReportSanitizer.text(doc.title), 19f, TEXT, 24f, 0f)
        flow.gap(2f)
        flow.paragraph("对象：${ReportSanitizer.subject(doc.subject)}", 9.2f, MUTED, 13f)
        flow.paragraph("生成时间：${ReportCenter.displayTimestamp(doc.generatedAt)}", 9.2f, MUTED, 13f)
        flow.gap(3f)
        flow.addNotice(doc.confidentialityNotice)
        doc.sections.forEach { section ->
            flow.sectionHeading(section.title)
            section.fields.forEach { flow.field(it.label, it.value) }
            if (section.fields.isNotEmpty()) flow.gap(3f)
            section.paragraphs.forEach { flow.paragraph(it) }
            section.table?.let { flow.table(it) }
            flow.gap(3f)
        }
        flow.paragraph("— ${doc.confidentialityNotice} —", 8.2f, MUTED, 13f)
        flow.addFooter()
        return writePdf(flow)
    }

    private fun wrap(text: String, width: Float, fontSize: Float): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")
        val out = ArrayList<String>()
        for (paragraph in normalized.split('\n')) {
            if (paragraph.isEmpty()) {
                out += ""
                continue
            }
            val current = StringBuilder()
            var currentWidth = 0f
            var offset = 0
            while (offset < paragraph.length) {
                val cp = paragraph.codePointAt(offset)
                offset += Character.charCount(cp)
                val ch = String(Character.toChars(cp))
                val charWidth = fontSize * when {
                    cp >= 0x2E80 -> 1.0f
                    cp == ' '.code -> 0.3f
                    cp in '0'.code..'9'.code || cp in 'A'.code..'Z'.code -> 0.62f
                    else -> 0.55f
                }
                if (current.isNotEmpty() && currentWidth + charWidth > width) {
                    out += current.toString()
                    current.setLength(0)
                    currentWidth = 0f
                }
                current.append(ch)
                currentWidth += charWidth
            }
            if (current.isNotEmpty()) out += current.toString()
        }
        return out.ifEmpty { listOf("") }
    }

    private fun colorOp(color: Rgb): String =
        "${fmt(color.r)} ${fmt(color.g)} ${fmt(color.b)} rg"

    private fun fmt(value: Float): String = String.format(Locale.ROOT, "%.3f", value)

    private fun hexText(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_16BE)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789ABCDEF"[v ushr 4])
            sb.append("0123456789ABCDEF"[v and 0x0F])
        }
        return sb.toString()
    }

    private fun contentStream(pages: List<List<PdfLine>>): List<ByteArray> {
        return pages.mapIndexed { pageIndex, lines ->
            val ops = StringBuilder()
            // 页眉强调线
            ops.append(colorOp(RULE)).append(" 0.8 w ")
            ops.append(fmt(MARGIN)).append(' ').append(fmt(PAGE_HEIGHT - MARGIN + 8f)).append(" m ")
            ops.append(fmt(PAGE_WIDTH - MARGIN)).append(' ').append(fmt(PAGE_HEIGHT - MARGIN + 8f))
                .append(" l S\n")
            for (line in lines) {
                when {
                    line.text == "__RULE__" -> {
                        ops.append(colorOp(line.color)).append(" 1 w ")
                        ops.append(fmt(MARGIN)).append(' ').append(fmt(line.baselineY)).append(" m ")
                        ops.append(fmt(PAGE_WIDTH - MARGIN)).append(' ').append(fmt(line.baselineY))
                            .append(" l S\n")
                    }
                    line.text.startsWith("__NOTICE_BG__") -> {
                        val firstBaseline = line.text.removePrefix("__NOTICE_BG__").toDouble().toFloat()
                        ops.append(colorOp(line.color)).append(' ')
                        ops.append(fmt(MARGIN)).append(' ').append(fmt(firstBaseline - 8f)).append(' ')
                        ops.append(fmt(PAGE_WIDTH - MARGIN - MARGIN)).append(' ')
                        ops.append(fmt(24f)).append(" re f\n")
                    }
                    line.fontSize > 0f && line.text.isNotEmpty() -> {
                        val x = if (line.baselineY == 24f) MARGIN else MARGIN + line.indent
                        ops.append("BT /F1 ").append(fmt(line.fontSize)).append(" Tf ")
                        ops.append(colorOp(line.color)).append(' ')
                        ops.append("1 0 0 1 ").append(fmt(x)).append(' ')
                        ops.append(fmt(line.baselineY)).append(" Tm <")
                        ops.append(hexText(line.text)).append("> Tj ET\n")
                    }
                }
            }
            // 页脚分隔线
            ops.append(colorOp(RULE)).append(" 0.5 w ")
            ops.append(fmt(MARGIN)).append(" 36 m ")
            ops.append(fmt(PAGE_WIDTH - MARGIN)).append(" 36 l S\n")
            ops.toString().toByteArray(Charsets.ISO_8859_1)
        }
    }

    private fun writePdf(flow: Flow): ByteArray {
        val streams = contentStream(flow.pages)
        val pageCount = streams.size
        // 1 Catalog, 2 Pages, 3 Type0 字体, 4 CIDFont, 5 FontDescriptor, 之后每页 Page + Contents。
        val objects = HashMap<Int, ByteArray>()
        objects[1] = "<< /Type /Catalog /Pages 2 0 R >>".toPdfBytes()
        val kids = (0 until pageCount).joinToString(" ") { "${6 + it * 2} 0 R" }
        objects[2] = "<< /Type /Pages /Kids [$kids] /Count $pageCount >>".toPdfBytes()
        objects[3] = (
            "<< /Type /Font /Subtype /Type0 /BaseFont /STSong-Light " +
                "/Encoding /UniGB-UCS2-H /DescendantFonts [4 0 R] >>"
            ).toPdfBytes()
        objects[4] = (
            "<< /Type /Font /Subtype /CIDFontType0 /BaseFont /STSong-Light " +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (GB1) /Supplement 2 >> " +
                "/FontDescriptor 5 0 R /DW 1000 >>"
            ).toPdfBytes()
        objects[5] = (
            "<< /Type /FontDescriptor /FontName /STSong-Light /Flags 4 " +
                "/FontBBox [-25 -254 1000 880] /ItalicAngle 0 /Ascent 880 " +
                "/Descent -120 /CapHeight 880 /StemV 80 >>"
            ).toPdfBytes()
        for (i in 0 until pageCount) {
            val pageId = 6 + i * 2
            val contentId = pageId + 1
            objects[pageId] = (
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${PAGE_WIDTH.toInt()} ${PAGE_HEIGHT.toInt()}] " +
                    "/Resources << /Font << /F1 3 0 R >> >> /Contents $contentId 0 R >>"
                ).toPdfBytes()
            val body = streams[i]
            val header = "<< /Length ${body.size} >>\nstream\n".toPdfBytes()
            val footer = "\nendstream".toPdfBytes()
            val combined = ByteArray(header.size + body.size + footer.size)
            System.arraycopy(header, 0, combined, 0, header.size)
            System.arraycopy(body, 0, combined, header.size, body.size)
            System.arraycopy(footer, 0, combined, header.size + body.size, footer.size)
            objects[contentId] = combined
        }

        val out = ByteArrayOutputStream()
        // 二进制注释行，兼容只按 ASCII 扫描头的解析器。
        out.write("%PDF-1.4\n%".toPdfBytes())
        out.write(byteArrayOf(0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
        val maxId = 5 + pageCount * 2
        val offsets = IntArray(maxId + 1)
        for (id in 1..maxId) {
            offsets[id] = out.size()
            out.write("$id 0 obj\n".toPdfBytes())
            val obj = objects[id] ?: error("missing pdf object $id")
            out.write(obj)
            out.write("\nendobj\n".toPdfBytes())
        }
        val xrefOffset = out.size()
        out.write("xref\n0 ${maxId + 1}\n".toPdfBytes())
        out.write("0000000000 65535 f \n".toPdfBytes())
        for (id in 1..maxId) {
            val entry = String.format(Locale.ROOT, "%010d 00000 n \n", offsets[id])
            out.write(entry.toPdfBytes())
        }
        out.write("trailer\n<< /Size ${maxId + 1} /Root 1 0 R >>\n".toPdfBytes())
        out.write("startxref\n$xrefOffset\n%%EOF\n".toPdfBytes())
        return out.toByteArray()
    }

    private fun String.toPdfBytes(): ByteArray = toByteArray(Charsets.ISO_8859_1)
}
