package dev.serephus.kibo.ime

enum class LayoutPreset(val id: String, val label: String) {
    QWERTY("qwerty", "QWERTY"),
    NORMAN("norman", "Norman"),
    DVORAK("dvorak", "Dvorak"),
    COLEMAK("colemak", "Colemak"),
    COLEMAK_DH("colemak-dh", "Colemak-DH"),
    WORKMAN("workman", "Workman"),
    QWERTZ("qwertz", "QWERTZ"),
    AZERTY("azerty", "AZERTY"),
    ;

    companion object {
        fun fromId(id: String?): LayoutPreset = entries.firstOrNull { it.id == id } ?: QWERTY
    }
}

sealed interface KeyAction {
    data class Letter(val char: Char) : KeyAction
    data class Text(val text: String) : KeyAction
    data object Shift : KeyAction
    data object Backspace : KeyAction
    data object Enter : KeyAction
    data object Space : KeyAction
    data object Language : KeyAction
    data object Symbols : KeyAction
    data object Letters : KeyAction
    data object SymbolPage : KeyAction
}

data class KeyDef(
    val label: String,
    val action: KeyAction,
    val weight: Float = 1f,
    val special: Boolean = false,
    val accent: Boolean = false,
)

data class KeyRow(val keys: List<KeyDef>)

data class KeyboardPage(val rows: List<KeyRow>)

/**
 * Layout data. Every preset shares the same four-row shape (ten keys, ten keys,
 * seven letters, then the bottom bar) so the geometry never changes when
 * switching; only the letters move. Each preset includes all 26 letters plus `;`
 * so Shuangpin schemes that put `ing` on the semicolon (Microsoft, Sogou,
 * Ziguang) remain fully typeable.
 *
 * Dvorak is compacted into ten slots per row: `q`, `j` and `k` take the three
 * leftmost top-row punctuation slots, keeping `p..l` and the home row in their
 * familiar positions, and `;` stays at the bottom left.
 */
object KeyboardLayouts {

    private val layouts: Map<LayoutPreset, List<List<KeyDef>>> = mapOf(
        LayoutPreset.QWERTY to rows(
            "qwertyuiop",
            "asdfghjkl;",
            "zxcvbnm",
        ),
        LayoutPreset.NORMAN to rows(
            "qwdfkjurl;",
            "asetgynioh",
            "zxcvbpm",
        ),
        LayoutPreset.DVORAK to rows(
            "qjkpyfgcrl",
            "aoeuidhtns",
            ";xbmwvz",
        ),
        LayoutPreset.COLEMAK to rows(
            "qwfpgjluy;",
            "arstdhneio",
            "zxcvbkm",
        ),
        LayoutPreset.COLEMAK_DH to rows(
            "qwfpbjluy;",
            "arstgmneio",
            "zxcdvkh",
        ),
        LayoutPreset.WORKMAN to rows(
            "qdrwbjfup;",
            "ashtgyneoi",
            "zxmcvkl",
        ),
        LayoutPreset.QWERTZ to rows(
            "qwertzuiop",
            "asdfghjkl;",
            "yxcvbnm",
        ),
        LayoutPreset.AZERTY to rows(
            "azertyuiop",
            "qsdfghjklm",
            "wxcvbn;",
        ),
    )

    private fun rows(vararg rows: String): List<List<KeyDef>> =
        rows.map { row -> row.map { letter(it) } }

    fun letterPage(
        preset: LayoutPreset,
        shift: Boolean,
        caps: Boolean,
        chinese: Boolean,
        chinesePunctuation: Boolean,
    ): KeyboardPage {
        val rows = layouts.getValue(preset)
        val uppercase = shift || caps
        val letterRows = rows.mapIndexed { index, letters ->
            val keys = letters.map { key ->
                if (uppercase && key.action is KeyAction.Letter) {
                    key.copy(label = key.label.uppercase())
                } else {
                    key
                }
            }.toMutableList()
            if (index == 2) {
                keys.add(
                    0,
                    KeyDef(
                        label = "⇧",
                        action = KeyAction.Shift,
                        weight = 1.45f,
                        special = true,
                        accent = uppercase,
                    ),
                )
                keys += KeyDef(
                    label = "⌫",
                    action = KeyAction.Backspace,
                    weight = 1.45f,
                    special = true,
                )
            }
            KeyRow(keys)
        }

        val comma = if (chinese && chinesePunctuation) "，" else ","
        val period = if (chinese && chinesePunctuation) "。" else "."
        val bottom = KeyRow(
            listOf(
                KeyDef(
                    label = if (chinese) "中" else "EN",
                    action = KeyAction.Language,
                    weight = 1.15f,
                    special = true,
                    accent = chinese,
                ),
                KeyDef("?123", KeyAction.Symbols, weight = 1.25f, special = true),
                KeyDef(comma, KeyAction.Text(comma), weight = 1f),
                KeyDef("space", KeyAction.Space, weight = 4.2f),
                KeyDef(period, KeyAction.Text(period), weight = 1f),
                KeyDef("⏎", KeyAction.Enter, weight = 1.45f, special = true),
            ),
        )

        return KeyboardPage(letterRows + bottom)
    }

    /** Swipeable symbol pages: each row holds ten keys, and the last key cycles pages. */
    private val symbolPageRows: List<List<List<KeyDef>>> = listOf(
        // Digits and the most common ASCII punctuation.
        listOf(
            row("1234567890"),
            row("@#$%&*-+()"),
            row("/\\\"':;!?[]"),
        ),
        // More ASCII, currency and common marks.
        listOf(
            row("~", "`", "|", "^", "<", ">", "=", "{", "}", "\\"),
            row("_€£¥·•°±×÷"),
            row("§©®™✓←→↑↓★"),
        ),
        // Full-width punctuation and brackets.
        listOf(
            row("，。、：！？“”‘’"),
            row("（）【】《》〈〉「」"),
            row("『』〖〗〔〕［］｛｝"),
        ),
        // Mathematics.
        listOf(
            row("≠≈≤≥∞√∑∏∫∂"),
            row("∆∇∈∉∩∪⊂⊃⊆⊇"),
            row("∅∴∵∝∥⊥∠⊿≡⌒"),
        ),
        // Arrows.
        listOf(
            row("↔↕⇐⇒⇑⇓⇔⇕↖↗"),
            row("↘↙↩↪⤴⤵⇦⇧⇩⇨"),
            row("⟵⟶⟷⟹⟸⟺⤳⇄⇆⇋"),
        ),
        // Stars, checks, media and weather.
        listOf(
            row("★☆✩✪✫✬✭✮✯✰"),
            row("✓✔✗✘☑☒☐♪♫♬"),
            row("☀☁☂☃☎☏♀♂⚡☯"),
        ),
        // Greek, lower case first.
        listOf(
            row("αβγδεζηθικ"),
            row("λμνξοπρστυ"),
            row("φχψωςΑΒΓΔΕ"),
        ),
        // Remaining Greek capitals and accented forms.
        listOf(
            row("ΖΗΘΙΚΛΜΝΞΟ"),
            row("ΠΡΣΤΥΦΧΨΩϑ"),
            row("ΆΈΉΊΌΎΏΐΰϊ"),
        ),
        // Units, legal marks and Roman numerals.
        listOf(
            row("°′″℃℉‰‱㎡㎥㎏"),
            row("µΩℓÅ℮№℗℠¶†"),
            row("ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ"),
        ),
    )

    val SYMBOL_PAGE_COUNT: Int get() = symbolPageRows.size

    fun symbolPage(
        page: Int,
        chinese: Boolean,
        chinesePunctuation: Boolean,
    ): KeyboardPage {
        val index = page.coerceIn(0, symbolPageRows.lastIndex)
        val rows = symbolPageRows[index]

        val comma = if (chinese && chinesePunctuation) "，" else ","
        val period = if (chinese && chinesePunctuation) "。" else "."
        val bottom = KeyRow(
            listOf(
                KeyDef("ABC", KeyAction.Letters, weight = 1.2f, special = true),
                KeyDef(
                    "${index + 1}/${symbolPageRows.size}",
                    KeyAction.SymbolPage,
                    weight = 1.2f,
                    special = true,
                ),
                KeyDef(comma, KeyAction.Text(comma), weight = 1f),
                KeyDef("space", KeyAction.Space, weight = 3.8f),
                KeyDef(period, KeyAction.Text(period), weight = 1f),
                KeyDef("⌫", KeyAction.Backspace, weight = 1.45f, special = true),
                KeyDef("⏎", KeyAction.Enter, weight = 1.45f, special = true),
            ),
        )
        return KeyboardPage(rows.map { KeyRow(it) } + bottom)
    }

    private fun row(symbols: String): List<KeyDef> =
        symbols.map { KeyDef(it.toString(), KeyAction.Text(it.toString())) }

    private fun row(vararg symbols: String): List<KeyDef> =
        symbols.map { KeyDef(it, KeyAction.Text(it)) }

    private fun letter(char: Char): KeyDef =
        KeyDef(char.toString(), KeyAction.Letter(char))
}
