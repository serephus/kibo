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
