/*
 * Copyright 2026 The MCT Kotlin Rebuild Authors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package de.syss.MifareClassicTool

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B5：MCDiffUtils 差异算法的 JVM 回归测试。
 *
 * 覆盖 [MCDiffUtils.diffIndexMap] 的四种语义：
 *  - 相同 dump 无差异；
 *  - 块内字符级差异定位；
 *  - 仅存在于 dump1 / dump2 的扇区标记；
 *  - 4K 扩展扇区（32+）参与比较。
 */
class McDiffUtilsTest {

    private fun block(value: Char): String = value.toString().repeat(32)

    @Test
    fun identicalDumpsProduceNoDiffIndices() {
        val dump = mapOf(
            0 to arrayOf(block('0'), block('0'), block('0'), block('0')),
            1 to arrayOf(block('1'), block('1'), block('1'), block('1'))
        )
        val diff = MCDiffUtils.diffIndexMap(dump, dump)

        assertEquals(2, diff.size)
        diff.values.forEach { sector ->
            sector.forEach { indices -> assertTrue(indices.isEmpty()) }
        }
    }

    @Test
    fun characterLevelDifferencesAreLocated() {
        val dump1 = mapOf(0 to arrayOf(block('0'), block('0'), block('0'), block('0')))
        // 第 2 块的索引 3 改为 'A'，其余保持
        val changed = block('0').toCharArray().also { it[3] = 'A' }.concatToString()
        val dump2 = mapOf(0 to arrayOf(block('0'), changed, block('0'), block('0')))

        val diff = MCDiffUtils.diffIndexMap(dump1, dump2)

        val sector0 = diff.getValue(0)
        assertEquals(4, sector0.size)
        assertTrue(sector0[0].isEmpty())
        assertArrayEquals(intArrayOf(3).toTypedArray(), sector0[1])
        assertTrue(sector0[2].isEmpty())
        assertTrue(sector0[3].isEmpty())
    }

    @Test
    fun sectorOnlyInOneDumpIsMarked() {
        val dump1 = mapOf(
            0 to arrayOf(block('0'), block('0'), block('0'), block('0')),
            1 to arrayOf(block('1'), block('1'), block('1'), block('1'))
        )
        val dump2 = mapOf(
            0 to arrayOf(block('0'), block('0'), block('0'), block('0')),
            2 to arrayOf(block('2'), block('2'), block('2'), block('2'))
        )

        val diff = MCDiffUtils.diffIndexMap(dump1, dump2)

        // 扇区 0 相同、扇区 1 仅 dump1、扇区 2 仅 dump2
        assertEquals(3, diff.size)
        assertTrue(diff.getValue(0).all { it.isEmpty() })
        assertEquals(0, diff.getValue(1).size)  // Array(0)：仅 dump1
        assertEquals(1, diff.getValue(2).size)  // Array(1)：仅 dump2
    }

    @Test
    fun extendedSectorsOf4kDumpParticipate() {
        val dump1 = mapOf(
            32 to arrayOf(block('3'), block('3'), block('3'), block('3'))
        )
        val changed = block('3').toCharArray().also { it[0] = 'F' }.concatToString()
        val dump2 = mapOf(
            32 to arrayOf(changed, block('3'), block('3'), block('3'))
        )

        val diff = MCDiffUtils.diffIndexMap(dump1, dump2)

        assertArrayEquals(intArrayOf(0).toTypedArray(), diff.getValue(32)[0])
        assertTrue(diff.getValue(32).drop(1).all { it.isEmpty() })
    }

    @Test
    fun emptyDumpsProduceEmptyResult() {
        assertEquals(0, MCDiffUtils.diffIndexMap(emptyMap(), emptyMap()).size)
    }
}
