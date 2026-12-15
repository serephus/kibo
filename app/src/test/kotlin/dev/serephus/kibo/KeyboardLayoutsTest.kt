package dev.serephus.kibo

import dev.serephus.kibo.ime.KeyAction
import dev.serephus.kibo.ime.KeyboardLayouts
import dev.serephus.kibo.ime.LayoutPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutsTest {

    private fun labels(preset: LayoutPreset): List<List<String>> =
        KeyboardLayouts.letterPage(
            preset = preset,
            shift = false,
            caps = false,
            chinese = false,
            chinesePunctuation = false,
        ).rows.map { row -> row.keys.map { it.label } }

    private fun letterRows(preset: LayoutPreset): List<String> {
        val rows = labels(preset)
        return listOf(
            rows[0].joinToString(""),
            rows[1].joinToString(""),
            rows[2].subList(1, rows[2].size - 1).joinToString(""),
        )
    }

    @Test
    fun qwertyRows() {
        val rows = labels(LayoutPreset.QWERTY)
        assertEquals("qwertyuiop".toList().map { it.toString() }, rows[0])
        assertEquals("asdfghjkl;".toList().map { it.toString() }, rows[1])
        assertEquals(listOf("⇧", "z", "x", "c", "v", "b", "n", "m", "⌫"), rows[2])
        assertEquals(listOf("EN", "?123", ",", "space", ".", "⏎"), rows[3])
    }

    @Test
    fun normanRows() {
        val rows = labels(LayoutPreset.NORMAN)
        assertEquals("qwdfkjurl;".toList().map { it.toString() }, rows[0])
        assertEquals("asetgynioh".toList().map { it.toString() }, rows[1])
        assertEquals(listOf("⇧", "z", "x", "c", "v", "b", "p", "m", "⌫"), rows[2])
    }

    @Test
    fun alternateLayoutRows() {
        assertEquals(
            listOf("qjkpyfgcrl", "aoeuidhtns", ";xbmwvz"),
            letterRows(LayoutPreset.DVORAK),
        )
        assertEquals(
            listOf("qwfpgjluy;", "arstdhneio", "zxcvbkm"),
            letterRows(LayoutPreset.COLEMAK),
        )
        assertEquals(
            listOf("qwfpbjluy;", "arstgmneio", "zxcdvkh"),
            letterRows(LayoutPreset.COLEMAK_DH),
        )
        assertEquals(
            listOf("qdrwbjfup;", "ashtgyneoi", "zxmcvkl"),
            letterRows(LayoutPreset.WORKMAN),
        )
        assertEquals(
            listOf("qwertzuiop", "asdfghjkl;", "yxcvbnm"),
            letterRows(LayoutPreset.QWERTZ),
        )
        assertEquals(
            listOf("azertyuiop", "qsdfghjklm", "wxcvbn;"),
            letterRows(LayoutPreset.AZERTY),
        )
    }

    @Test
    fun everyPresetHasAllLettersAndSemicolon() {
        for (preset in LayoutPreset.entries) {
            val rows = labels(preset)
            val letters = letterRows(preset)
            val all = letters.joinToString("")
            assertEquals(preset.label, 26 + 1, all.length)
            assertEquals(
                preset.label,
                (('a'..'z') + ';').sorted(),
                all.toList().sorted(),
            )
            assertEquals("${preset.label} should have ten top-row keys", 10, letters[0].length)
            assertEquals("${preset.label} should have ten home-row keys", 10, letters[1].length)
            assertEquals("${preset.label} should have seven bottom-row keys", 7, letters[2].length)
            assertEquals("${preset.label} bottom row with shift and backspace", 9, rows[2].size)
        }
    }

    @Test
    fun shiftUppercasesLetters() {
        val rows = KeyboardLayouts.letterPage(
            preset = LayoutPreset.NORMAN,
            shift = true,
            caps = false,
            chinese = false,
            chinesePunctuation = false,
        ).rows
        assertEquals("A", rows[1].keys[0].label)
        assertEquals("H", rows[1].keys[9].label)
    }

    @Test
    fun chineseLabelsUseFullWidthPunctuation() {
        val rows = KeyboardLayouts.letterPage(
            preset = LayoutPreset.QWERTY,
            shift = false,
            caps = false,
            chinese = true,
            chinesePunctuation = true,
        ).rows
        assertEquals("中", rows[3].keys[0].label)
        assertEquals("，", rows[3].keys[2].label)
        assertTrue(rows[3].keys[2].label == "，")
    }

    @Test
    fun everyPageHasBackspace() {
        val letter = KeyboardLayouts.letterPage(
            preset = LayoutPreset.QWERTY,
            shift = false,
            caps = false,
            chinese = true,
            chinesePunctuation = true,
        ).rows
        assertTrue(letter.any { row -> row.keys.any { it.action == KeyAction.Backspace } })

        for (page in 0 until KeyboardLayouts.SYMBOL_PAGE_COUNT) {
            val rows = KeyboardLayouts.symbolPage(page, chinese = true, chinesePunctuation = true).rows
            assertTrue(
                "symbol page $page has no backspace",
                rows.any { row -> row.keys.any { it.action == KeyAction.Backspace } },
            )
        }
    }

    @Test
    fun symbolPagesAreFullSize() {
        val pageCount = KeyboardLayouts.SYMBOL_PAGE_COUNT
        assertTrue("expected a rich symbol palette", pageCount >= 8)

        for (page in 0 until pageCount) {
            val rows = KeyboardLayouts.symbolPage(
                page,
                chinese = true,
                chinesePunctuation = true,
            ).rows
            assertEquals(4, rows.size)
            for (row in 0 until 3) {
                assertEquals(
                    "symbol page $page row $row should have ten keys",
                    10,
                    rows[row].keys.size,
                )
            }
            assertEquals("${page + 1}/$pageCount", rows[3].keys[1].label)
        }
    }
}
