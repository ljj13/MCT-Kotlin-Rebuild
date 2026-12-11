package de.syss.MifareClassicTool

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 版本展示一致性回归：防止 About 页 / 诊断报告再次硬编码版本号。
 *
 * 背景：v1.0.1 首次发版时 About 页仍显示 "1.0.0（4.3.1）"，因为该文案是
 * 字面量而非来自 PackageManager。此处用静态源码断言兜底。
 */
class VersionDisplayConsistencyTest {

    private fun source(relative: String): String {
        val moduleDir = File("").absoluteFile
        return File(moduleDir, relative).readText()
    }

    @Test
    fun aboutDialog_usesRuntimeVersionName() {
        val text = source("src/main/java/de/syss/MifareClassicTool/ui/main/MctAboutDialog.kt")
        assertTrue(
            "About 页必须从 Common.getVersionName() 读取版本号",
            text.contains("Common.getVersionName()")
        )
        assertFalse(
            "About 页不得硬编码 v1.0.x 版本号",
            Regex("""v1\.\d+\.\d+""").containsMatchIn(text)
        )
    }

    @Test
    fun hceDiagnostics_usesRuntimeVersionName() {
        val text = source("src/main/java/de/syss/MifareClassicTool/emulation/hce/HceManager.kt")
        assertTrue(text.contains("Common.getVersionName()"))
        assertFalse(Regex("""v1\.\d+\.\d+""").containsMatchIn(text))
    }

    @Test
    fun versionNameFlowsFromBuildConfigToAbout() {
        val gradle = source("build.gradle")
        val match = Regex("""versionName\s+'([^']+)'""").find(gradle)
        assertTrue("build.gradle 必须声明 versionName", match != null)
        assertTrue(
            "versionName 应为 1.x 版本号，实际: ${match?.groupValues?.get(1)}",
            match!!.groupValues[1].startsWith("1.")
        )
    }
}
