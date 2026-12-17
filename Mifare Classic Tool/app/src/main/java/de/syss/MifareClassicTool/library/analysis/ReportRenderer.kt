package de.syss.MifareClassicTool.library.analysis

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
        ReportFormat.PDF -> ReportPdfRenderer.render(document)
    }

    /** 界面上直接展示的纯文本预览（与 Markdown 导出内容一致，不包含隐藏原始数据）。 */
    fun previewText(document: ReportDocument): String = ReportCenter.markdown(document)

    fun mimeType(format: ReportFormat): String = format.mimeType

    fun extension(format: ReportFormat): String = format.extension

    private val safeFileName = Regex("[^A-Za-z0-9._-]")

    /** 报告文件名全部由受控前缀 + UTC 时间戳生成，不含用户输入。 */
    fun safeFileName(document: ReportDocument, format: ReportFormat): String =
        document.fileName(format).replace(safeFileName, "_")
}
