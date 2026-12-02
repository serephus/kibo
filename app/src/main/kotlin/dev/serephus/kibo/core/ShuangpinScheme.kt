package dev.serephus.kibo.core

/**
 * The canonical set of pinyin finals understood by the engine.
 *
 * `v` stands for ü. `ue` only occurs after j/q/x/y (jué, què, xué, yuè);
 * the other ü finals are written as `ve`, `van` and `vn` after n/l (nüè,
 * lüè ...). Keeping the written form means a dictionary entry can be
 * displayed without a reverse conversion table.
 */
val PINYIN_FINALS: List<String> = listOf(
    "a", "o", "e", "i", "u", "v",
    "ai", "ei", "ao", "ou", "an", "en", "ang", "eng", "er",
    "ia", "ie", "iao", "iu", "ian", "in", "iang", "ing", "iong", "ong",
    "ua", "uo", "uai", "ui", "uan", "un", "uang",
    "ve", "van", "vn", "ue",
)

/** Human readable labels for the finals, used by the custom scheme editor. */
val PINYIN_FINAL_LABELS: Map<String, String> = buildMap {
    PINYIN_FINALS.forEach { put(it, it) }
    put("v", "v / ü")
    put("ve", "ve / üe")
    put("van", "van / üan")
    put("vn", "vn / ün")
    put("ue", "ue (j/q/x/y)")
}

enum class ZeroInitialMode {
    /** 小鹤 / 自然码: a → aa, ai → ad, ang → ah. */
    DOUBLE_FIRST,

    /** 微软 / 搜狗 / 紫光 / 智能ABC: a → oa, ai → ol, ang → oh. */
    O_PREFIX,
}

data class SchemeAliases(
    /** j/q/x/y + u can also be typed with the ü key (ju and jv, jy ...). */
    val jqxyUAsV: Boolean = true,
    /** 微软双拼 also accepts `v` for üe (jue → jv). */
    val ueAsV: Boolean = false,
)

data class ShuangpinScheme(
    val id: String,
    val name: String,
    val zhKey: Char,
    val chKey: Char,
    val shKey: Char,
    val finals: Map<String, Char>,
    val zeroInitial: ZeroInitialMode,
    val aliases: SchemeAliases = SchemeAliases(),
) {
    val usesSemicolon: Boolean get() = finals.values.any { it == ';' }

    private fun initialKey(initial: String): Char = when (initial) {
        "zh" -> zhKey
        "ch" -> chKey
        "sh" -> shKey
        else -> initial[0]
    }

    private fun finalKey(final: String): Char? = finals[final]

    /**
     * All key sequences that produce [syllable] under this scheme. Usually one,
     * but j/q/x/y + u and the 微软 üe shortcut produce aliases as well.
     */
    fun encode(syllable: String): List<String> {
        val s = syllable.trim().lowercase()
        if (s.isEmpty()) return emptyList()
        val (initial, final) = splitPinyin(s)
        if (initial.isEmpty()) {
            val key = finalKey(final) ?: return emptyList()
            val base = when (zeroInitial) {
                ZeroInitialMode.DOUBLE_FIRST -> "${s[0]}$key"
                ZeroInitialMode.O_PREFIX -> "o$key"
            }
            return listOf(base)
        }

        val key = finalKey(final) ?: return emptyList()
        val base = "${initialKey(initial)}$key"
        val result = LinkedHashSet<String>()
        result += base

        if (aliases.jqxyUAsV && initial in JQXY && final == "u") {
            finalKey("v")?.let { result += "${initialKey(initial)}$it" }
        }
        if (aliases.ueAsV && (final == "ve" || final == "ue")) {
            result += "${initialKey(initial)}v"
        }
        return result.toList()
    }

    fun encodeText(text: String): String = text
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString("") { syllable -> encode(syllable).firstOrNull() ?: syllable }

    companion object {
        val JQXY = setOf("j", "q", "x", "y")

        private val INITIALS_LONG = listOf("zh", "ch", "sh")

        fun splitPinyin(syllable: String): Pair<String, String> {
            val s = syllable.lowercase()
            for (initial in INITIALS_LONG) {
                if (s.startsWith(initial)) return initial to s.substring(initial.length)
            }
            if (s.length >= 2 && s[0] in 'a'..'z' && s[0] !in "aoeiuv") {
                return s.substring(0, 1) to s.substring(1)
            }
            return "" to s
        }
    }
}

object BuiltinSchemes {
    private fun scheme(
        id: String,
        name: String,
        zh: Char,
        ch: Char,
        sh: Char,
        zero: ZeroInitialMode,
        aliases: SchemeAliases = SchemeAliases(),
        finals: Map<String, Char>,
    ) = ShuangpinScheme(id, name, zh, ch, sh, finals, zero, aliases)

    private fun finals(vararg values: Pair<String, Char>): Map<String, Char> =
        values.toMap()

    val XIAOHE = scheme(
        id = "xiaohe",
        name = "Xiaohe 小鹤",
        zh = 'v', ch = 'i', sh = 'u',
        zero = ZeroInitialMode.DOUBLE_FIRST,
        finals = finals(
            "a" to 'a', "o" to 'o', "e" to 'e', "i" to 'i', "u" to 'u', "v" to 'v',
            "ai" to 'd', "ei" to 'w', "ao" to 'c', "ou" to 'z',
            "an" to 'j', "en" to 'f', "ang" to 'h', "eng" to 'g', "er" to 'r',
            "ia" to 'x', "ie" to 'p', "iao" to 'n', "iu" to 'q',
            "ian" to 'm', "in" to 'b', "iang" to 'l', "ing" to 'k', "iong" to 's', "ong" to 's',
            "ua" to 'x', "uo" to 'o', "uai" to 'k', "ui" to 'v',
            "uan" to 'r', "un" to 'y', "uang" to 'l',
            "ve" to 't', "van" to 'r', "vn" to 'y', "ue" to 't',
        ),
    )

    val NYX = scheme(
        id = "nyx",
        name = "Nyx 自定义",
        zh = 'v', ch = 'i', sh = 'u',
        zero = ZeroInitialMode.O_PREFIX,
        // Copied from ~/dev/nyx/modules/features/fcitx5.nix (fcitx5 sp.dat).
        // Finals not listed there use their own key; ue/ve share K, uan/üan
        // share R and un/ün share J, matching fcitx5's custom profile.
        finals = finals(
            "a" to 'a', "o" to 'o', "e" to 'e', "i" to 'i', "u" to 'u', "v" to 'v',
            "ai" to 'd', "ei" to 'w', "ao" to 'c', "ou" to 'z',
            "an" to 'n', "en" to 't', "ang" to 'y', "eng" to 'g', "er" to 'r',
            "ia" to 'x', "ie" to 'h', "iao" to 'b', "iu" to 'q',
            "ian" to 'm', "in" to 'p', "iang" to 'l', "ing" to 'f', "iong" to 's',
            "ua" to 'x', "uo" to 'o', "uai" to 'f', "ui" to 'v',
            "uan" to 'r', "un" to 'j', "uang" to 'l',
            "ve" to 'k', "van" to 'r', "vn" to 'j', "ue" to 'k',
            "ong" to 's',
        ),
    )

    val ZIRANMA = scheme(
        id = "ziranma",
        name = "Ziranma 自然码",
        zh = 'v', ch = 'i', sh = 'u',
        zero = ZeroInitialMode.DOUBLE_FIRST,
        finals = finals(
            "a" to 'a', "o" to 'o', "e" to 'e', "i" to 'i', "u" to 'u', "v" to 'v',
            "ai" to 'l', "ei" to 'z', "ao" to 'k', "ou" to 'b',
            "an" to 'j', "en" to 'f', "ang" to 'h', "eng" to 'g', "er" to 'r',
            "ia" to 'w', "ie" to 'x', "iao" to 'c', "iu" to 'q',
            "ian" to 'm', "in" to 'n', "iang" to 'd', "ing" to 'y', "iong" to 's', "ong" to 's',
            "ua" to 'w', "uo" to 'o', "uai" to 'y', "ui" to 'v',
            "uan" to 'r', "un" to 'p', "uang" to 'd',
            "ve" to 't', "van" to 'r', "vn" to 'p', "ue" to 't',
        ),
    )

    val MSPY = scheme(
        id = "mspy",
        name = "Microsoft 微软",
        zh = 'v', ch = 'i', sh = 'u',
        zero = ZeroInitialMode.O_PREFIX,
        aliases = SchemeAliases(ueAsV = true),
        finals = finals(
            "a" to 'a', "o" to 'o', "e" to 'e', "i" to 'i', "u" to 'u', "v" to 'y',
            "ai" to 'l', "ei" to 'z', "ao" to 'k', "ou" to 'b',
            "an" to 'j', "en" to 'f', "ang" to 'h', "eng" to 'g', "er" to 'r',
            "ia" to 'w', "ie" to 'x', "iao" to 'c', "iu" to 'q',
            "ian" to 'm', "in" to 'n', "iang" to 'd', "ing" to ';', "iong" to 's', "ong" to 's',
            "ua" to 'w', "uo" to 'o', "uai" to 'y', "ui" to 'v',
            "uan" to 'r', "un" to 'p', "uang" to 'd',
            "ve" to 't', "van" to 'r', "vn" to 'p', "ue" to 't',
        ),
    )

    val SOGOU = scheme(
        id = "sogou",
        name = "Sogou 搜狗",
        zh = 'v', ch = 'i', sh = 'u',
        zero = ZeroInitialMode.O_PREFIX,
        finals = finals(
            "a" to 'a', "o" to 'o', "e" to 'e', "i" to 'i', "u" to 'u', "v" to 'y',
            "ai" to 'l', "ei" to 'z', "ao" to 'k', "ou" to 'b',
            "an" to 'j', "en" to 'f', "ang" to 'h', "eng" to 'g', "er" to 'r',
            "ia" to 'w', "ie" to 'x', "iao" to 'c', "iu" to 'q',
            "ian" to 'm', "in" to 'n', "iang" to 'd', "ing" to ';', "iong" to 's', "ong" to 's',
            "ua" to 'w', "uo" to 'o', "uai" to 'y', "ui" to 'v',
            "uan" to 'r', "un" to 'p', "uang" to 'd',
            "ve" to 't', "van" to 'r', "vn" to 'p', "ue" to 't',
        ),
    )

    val ZIGUANG = scheme(
        id = "ziguang",
        name = "Ziguang 紫光",
        zh = 'u', ch = 'a', sh = 'i',
        zero = ZeroInitialMode.O_PREFIX,
        finals = finals(
            "a" to 'a', "o" to 'o', "e" to 'e', "i" to 'i', "u" to 'u', "v" to 'v',
            "ai" to 'p', "ei" to 'k', "ao" to 'q', "ou" to 'z',
            "an" to 'r', "en" to 'w', "ang" to 's', "eng" to 't', "er" to 'j',
            "ia" to 'x', "ie" to 'd', "iao" to 'b', "iu" to 'j',
            "ian" to 'f', "in" to 'y', "iang" to 'g', "ing" to ';', "iong" to 'h', "ong" to 'h',
            "ua" to 'x', "uo" to 'o', "uai" to 'y', "ui" to 'n',
            "uan" to 'l', "un" to 'm', "uang" to 'g',
            "ve" to 'n', "van" to 'l', "vn" to 'm', "ue" to 'n',
        ),
    )

    val ABC = scheme(
        id = "abc",
        name = "ABC 智能ABC",
        zh = 'a', ch = 'e', sh = 'v',
        zero = ZeroInitialMode.O_PREFIX,
        finals = finals(
            "a" to 'a', "o" to 'o', "e" to 'e', "i" to 'i', "u" to 'u', "v" to 'v',
            "ai" to 'l', "ei" to 'q', "ao" to 'k', "ou" to 'b',
            "an" to 'j', "en" to 'f', "ang" to 'h', "eng" to 'g', "er" to 'r',
            "ia" to 'd', "ie" to 'x', "iao" to 'z', "iu" to 'r',
            "ian" to 'w', "in" to 'c', "iang" to 't', "ing" to 'y', "iong" to 's', "ong" to 's',
            "ua" to 'd', "uo" to 'o', "uai" to 'c', "ui" to 'm',
            "uan" to 'p', "un" to 'n', "uang" to 't',
            "ve" to 'm', "van" to 'p', "vn" to 'n', "ue" to 'm',
        ),
    )

    val ALL: List<ShuangpinScheme> = listOf(XIAOHE, NYX, ZIRANMA, MSPY, SOGOU, ZIGUANG, ABC)

    fun byId(id: String): ShuangpinScheme? = ALL.firstOrNull { it.id == id }
}

/** Serialization used by SharedPreferences; avoids android.org.json so it is unit-testable. */
object SchemeCodec {
    fun encode(scheme: ShuangpinScheme): String = buildString {
        append("name=").append(scheme.name).append('\n')
        append("zh=").append(scheme.zhKey).append('\n')
        append("ch=").append(scheme.chKey).append('\n')
        append("sh=").append(scheme.shKey).append('\n')
        append("zero=").append(scheme.zeroInitial.name).append('\n')
        append("jqxy=").append(if (scheme.aliases.jqxyUAsV) '1' else '0').append('\n')
        append("uev=").append(if (scheme.aliases.ueAsV) '1' else '0').append('\n')
        append("finals=")
        scheme.finals.entries.joinTo(this, separator = ",") { (k, v) -> "$k:$v" }
    }

    fun decode(text: String, fallback: ShuangpinScheme): ShuangpinScheme {
        val values = text.lineSequence()
            .mapNotNull { line ->
                val index = line.indexOf('=')
                if (index <= 0) null else line.substring(0, index) to line.substring(index + 1)
            }
            .toMap()
        val finals = values["finals"]?.split(',')?.mapNotNull { item ->
            val index = item.indexOf(':')
            if (index <= 0 || index != item.lastIndex - 1) return@mapNotNull null
            item.substring(0, index) to item[item.lastIndex]
        }?.toMap() ?: fallback.finals
        if (finals.isEmpty()) return fallback
        fun char(key: String, default: Char): Char =
            values[key]?.firstOrNull() ?: default
        return ShuangpinScheme(
            id = "custom",
            name = values["name"]?.ifBlank { null } ?: "Custom",
            zhKey = char("zh", fallback.zhKey),
            chKey = char("ch", fallback.chKey),
            shKey = char("sh", fallback.shKey),
            finals = finals,
            zeroInitial = runCatching {
                ZeroInitialMode.valueOf(values["zero"] ?: fallback.zeroInitial.name)
            }.getOrDefault(fallback.zeroInitial),
            aliases = SchemeAliases(
                jqxyUAsV = values["jqxy"]?.firstOrNull() != '0',
                ueAsV = values["uev"]?.firstOrNull() == '1',
            ),
        )
    }
}
