package dev.serephus.kibo

import dev.serephus.kibo.core.BuiltinSchemes
import dev.serephus.kibo.core.CandidateEngine
import dev.serephus.kibo.core.DictEntry
import dev.serephus.kibo.core.KiboDictionary
import dev.serephus.kibo.core.PINYIN_FINALS
import dev.serephus.kibo.core.SchemeCodec
import dev.serephus.kibo.core.UserPhrase
import dev.serephus.kibo.core.UserPhrases
import dev.serephus.kibo.core.WordFrequency
import dev.serephus.kibo.core.ZeroInitialMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShuangpinSchemeTest {

    @Test
    fun xiaoheKnownCodes() {
        val scheme = BuiltinSchemes.XIAOHE
        assertEquals("ni", scheme.encode("ni").first())
        assertEquals("hc", scheme.encode("hao").first())
        assertEquals("ul", scheme.encode("shuang").first())
        assertEquals("vs", scheme.encode("zhong").first())
        assertEquals("xk", scheme.encode("xing").first())
        assertEquals("jt", scheme.encode("jue").first())
        assertEquals("nv", scheme.encode("nv").first())
        assertEquals("ad", scheme.encode("ai").first())
        assertEquals("ah", scheme.encode("ang").first())
        assertEquals("er", scheme.encode("er").first())
        assertEquals("oz", scheme.encode("ou").first())
        assertEquals("oo", scheme.encode("o").first())
        assertEquals("ee", scheme.encode("e").first())
    }

    @Test
    fun nyxCustomProfileCodes() {
        val scheme = BuiltinSchemes.NYX
        assertEquals(ZeroInitialMode.O_PREFIX, scheme.zeroInitial)
        assertEquals('v', scheme.zhKey)
        assertEquals('i', scheme.chKey)
        assertEquals('u', scheme.shKey)
        val expected = mapOf(
            "ai" to 'd', "an" to 'n', "ang" to 'y', "ao" to 'c',
            "ei" to 'w', "en" to 't', "eng" to 'g', "er" to 'r',
            "ia" to 'x', "ian" to 'm', "iang" to 'l', "iao" to 'b',
            "ie" to 'h', "in" to 'p', "ing" to 'f', "iong" to 's', "iu" to 'q',
            "ong" to 's', "ou" to 'z',
            "ua" to 'x', "uai" to 'f', "uan" to 'r', "uang" to 'l',
            "ue" to 'k', "ui" to 'v', "un" to 'j', "uo" to 'o',
        )
        expected.forEach { (final, key) ->
            assertEquals("final $final", key, scheme.finals[final])
        }
        assertEquals('a', scheme.finals["a"])
        assertEquals('o', scheme.finals["o"])
        assertEquals('e', scheme.finals["e"])
        assertEquals('i', scheme.finals["i"])
        assertEquals('u', scheme.finals["u"])
        assertEquals('v', scheme.finals["v"])
        assertEquals('k', scheme.finals["ve"])
        assertEquals('r', scheme.finals["van"])
        assertEquals('j', scheme.finals["vn"])

        assertEquals("ni", scheme.encode("ni").first())
        assertEquals("hc", scheme.encode("hao").first())
        assertEquals("xf", scheme.encode("xing").first())
        assertEquals("xk", scheme.encode("xue").first())
        assertEquals("jk", scheme.encode("jue").first())
        assertEquals("jj", scheme.encode("jun").first())
        assertEquals("jr", scheme.encode("juan").first())
        assertEquals("ul", scheme.encode("shuang").first())
        assertEquals("vs", scheme.encode("zhong").first())
        assertEquals("nv", scheme.encode("nv").first())
        assertEquals("oa", scheme.encode("a").first())
        assertEquals("oe", scheme.encode("e").first())
        assertEquals("od", scheme.encode("ai").first())
        assertEquals("on", scheme.encode("an").first())
        assertEquals("oy", scheme.encode("ang").first())
        assertEquals("ow", scheme.encode("ei").first())
        assertEquals("or", scheme.encode("er").first())
        assertEquals("oz", scheme.encode("ou").first())
        assertEquals("yk", scheme.encode("yue").first())
        assertEquals("yr", scheme.encode("yuan").first())
    }

    @Test
    fun naturalCodes() {
        val scheme = BuiltinSchemes.ZIRANMA
        assertEquals("nihk", scheme.encode("ni").first() + scheme.encode("hao").first())
        assertEquals("ud", scheme.encode("shuang").first())
        assertEquals("al", scheme.encode("ai").first())
        assertEquals("ah", scheme.encode("ang").first())
        assertEquals("nt", scheme.encode("nve").first())
    }

    @Test
    fun microsoftCodes() {
        val scheme = BuiltinSchemes.MSPY
        assertEquals("x;", scheme.encode("xing").first())
        assertEquals("ny", scheme.encode("nv").first())
        assertEquals("ol", scheme.encode("ai").first())
        assertEquals("oh", scheme.encode("ang").first())
        assertEquals("jt", scheme.encode("jue").first())
        assertTrue(scheme.encode("jue").contains("jv"))
        assertEquals("ju", scheme.encode("ju").first())
        assertTrue(scheme.encode("ju").contains("jy"))
        assertTrue(scheme.usesSemicolon)
    }

    @Test
    fun ziguangCodes() {
        val scheme = BuiltinSchemes.ZIGUANG
        assertEquals("ig", scheme.encode("shuang").first())
        assertEquals("uh", scheme.encode("zhong").first())
        assertEquals("xn", scheme.encode("xue").first())
        assertEquals("op", scheme.encode("ai").first())
        assertEquals("nv", scheme.encode("nv").first())
        assertEquals("jn", scheme.encode("jue").first())
        assertEquals("x;", scheme.encode("xing").first())
        assertEquals("ii", scheme.encode("shi").first())
    }

    @Test
    fun abcCodes() {
        val scheme = BuiltinSchemes.ABC
        assertEquals("vt", scheme.encode("shuang").first())
        assertEquals("as", scheme.encode("zhong").first())
        assertEquals("ei", scheme.encode("chi").first())
        assertEquals("vi", scheme.encode("shi").first())
        assertEquals("xy", scheme.encode("xing").first())
        assertEquals("jm", scheme.encode("jue").first())
        assertEquals("ol", scheme.encode("ai").first())
    }

    @Test
    fun everyBuiltinCoversEveryFinal() {
        BuiltinSchemes.ALL.forEach { scheme ->
            PINYIN_FINALS.forEach { final ->
                assertNotNull("${scheme.id} missing final $final", scheme.finals[final])
            }
            assertTrue(scheme.finals.values.all { it in 'a'..'z' || it == ';' })
        }
    }

    @Test
    fun customSchemeRoundTrip() {
        val original = BuiltinSchemes.XIAOHE.copy(
            id = "custom",
            name = "My Scheme",
            zeroInitial = ZeroInitialMode.O_PREFIX,
        )
        val decoded = SchemeCodec.decode(SchemeCodec.encode(original), BuiltinSchemes.XIAOHE)
        assertEquals(original.name, decoded.name)
        assertEquals(original.zhKey, decoded.zhKey)
        assertEquals(original.chKey, decoded.chKey)
        assertEquals(original.shKey, decoded.shKey)
        assertEquals(original.zeroInitial, decoded.zeroInitial)
        assertEquals(original.finals, decoded.finals)
        assertTrue(decoded.aliases.jqxyUAsV)
        assertFalse(decoded.aliases.ueAsV)
    }

    @Test
    fun dictionaryAssetParsesAndMatchesCommonWords() {
        val file = listOf(
            File("src/main/assets/kibo_dict.bin"),
            File("app/src/main/assets/kibo_dict.bin"),
        ).firstOrNull { it.exists() }
        assertNotNull("dictionary asset not found", file)

        val dictionary = file!!.inputStream().use { KiboDictionary.read(it) }
        assertTrue("dictionary too small", dictionary.entries.size > 50_000)
        assertTrue("syllable count", dictionary.syllables.size > 400)
        assertTrue("no 你好", dictionary.entries.any { it.word == "你好" })

        val engine = CandidateEngine(BuiltinSchemes.XIAOHE, dictionary)
        assertEquals("你好", engine.words("nihc").first())
        assertEquals("中国", engine.words("vsgo").first())
        assertEquals("银行", engine.words("ybhh").first())
        assertEquals("重庆", engine.words("isqk").first())
        assertEquals("ni hao", engine.displayPinyin("nihc"))

        val ms = CandidateEngine(BuiltinSchemes.MSPY, dictionary)
        assertEquals("你好", ms.words("nihk").first())
        assertTrue(ms.words("x;").contains("星"))

        val ziguang = CandidateEngine(BuiltinSchemes.ZIGUANG, dictionary)
        assertEquals("双", ziguang.words("ig").first())
        assertEquals("爱", ziguang.words("op").first())

        val nyx = CandidateEngine(BuiltinSchemes.NYX, dictionary)
        assertEquals("你好", nyx.words("nihc").first())
        assertTrue(nyx.words("xf").contains("星"))
        assertTrue(nyx.words("od").contains("爱"))

        fun nyxCode(vararg syllables: String): String =
            syllables.joinToString("") { syllable -> nyx.scheme.encode(syllable).first() }

        // Sentence composition: multiple dictionary words combined into one
        // candidate even when the complete phrase is not a dictionary entry.
        assertEquals("我的", nyx.words(nyxCode("wo", "de")).first())
        assertTrue(nyx.words(nyxCode("wo", "shi")).contains("我是"))
        assertTrue(nyx.words(nyxCode("wo", "ai", "bei", "jing")).contains("我爱北京"))
        assertTrue(nyx.words(nyxCode("wo", "bu", "zhi", "dao")).contains("我不知道"))
        assertTrue(nyx.words(nyxCode("jin", "tian", "tian", "qi")).contains("今天天气"))
        assertTrue(nyx.words(nyxCode("ni", "hao", "ma")).contains("你好吗"))
        assertTrue(nyx.words(nyxCode("duo", "shao", "qian")).contains("多少钱"))

        // A single trailing key still produces useful candidates: "wod" is
        // wo + any syllable starting with d, before the final key is typed.
        val partial = engine.words("wod")
        assertEquals("我的", partial.first())
        assertTrue("partial input misses 我对: $partial", partial.contains("我对"))
        assertTrue("partial input misses 我等: $partial", partial.contains("我等"))
        assertTrue("expected several partial candidates: $partial", partial.size >= 6)

        // Prefix candidates let a phrase be assembled one word at a time: 我
        // consumes only "wo", leaving "de" in the buffer.
        val wordByWord = engine.candidates("wode")
        val wo = wordByWord.firstOrNull { it.word == "我" }
        assertNotNull("missing 我 from the wo prefix", wo)
        assertEquals(2, wo!!.consumed)

        // Curated conversational phrases are present as first-class words.
        assertEquals("我对", engine.words("wodv").first())
        assertEquals("我想", engine.words("woxl").first())
        assertEquals("谢谢你", engine.words("xpxpni").first())
    }

    @Test
    fun dictionaryFormatCanBeReadBack() {
        val dictionary = KiboDictionary(
            syllables = listOf("ni", "hao"),
            entries = listOf(
                DictEntry("你", intArrayOf(0), 5),
                DictEntry("你好", intArrayOf(0, 1), 10),
            ),
        )
        val engine = CandidateEngine(BuiltinSchemes.XIAOHE, dictionary)
        assertEquals("你好", engine.words("nihc").first())
        assertEquals("你", engine.words("ni").first())
    }

    @Test
    fun pickedCandidatesRiseInFrequencyOrder() {
        val dictionary = KiboDictionary(
            syllables = listOf("ni", "hao"),
            entries = listOf(
                DictEntry("你", intArrayOf(0), 5000),
                DictEntry("泥", intArrayOf(0), 900),
                DictEntry("呢", intArrayOf(0), 100),
            ),
        )
        val plain = CandidateEngine(BuiltinSchemes.XIAOHE, dictionary)
        assertEquals("你", plain.words("ni").first())

        val learned = CandidateEngine(
            BuiltinSchemes.XIAOHE,
            dictionary,
            WordFrequency { word -> if (word == "呢") 1 else 0 },
        )
        assertEquals("呢", learned.words("ni").first())
    }

    private fun CandidateEngine.words(buffer: String): List<String> =
        candidates(buffer).map { it.word }

    @Test
    fun prefixCandidatesCompleteAWordAtATime() {
        val dictionary = KiboDictionary(
            syllables = listOf("wo", "de"),
            entries = listOf(
                DictEntry("我", intArrayOf(0), 1000),
                DictEntry("的", intArrayOf(1), 900),
            ),
        )
        val engine = CandidateEngine(BuiltinSchemes.XIAOHE, dictionary)
        val candidates = engine.candidates("wode")

        // 我的 is composed from 我 + 的 even though it is not a dictionary
        // word, and it covers the whole buffer.
        val phrase = candidates.firstOrNull { it.word == "我的" }
        assertNotNull("missing composed 我的: ${candidates.map { it.word }}", phrase)
        assertEquals(4, phrase!!.consumed)

        // 我 only comes from the "wo" prefix, so picking it leaves "de".
        val first = candidates.firstOrNull { it.word == "我" }
        assertNotNull("missing prefix candidate 我: ${candidates.map { it.word }}", first)
        assertEquals(2, first!!.consumed)
    }

    @Test
    fun finishingAPhraseAddsItToTheUserDictionary() {
        val dictionary = KiboDictionary(
            syllables = listOf("wo", "de"),
            entries = listOf(
                DictEntry("我", intArrayOf(0), 1000),
                DictEntry("的", intArrayOf(1), 900),
            ),
        )
        val store = InMemoryUserPhrases()
        val engine = CandidateEngine(BuiltinSchemes.XIAOHE, dictionary, userPhrases = store)

        val phrase = engine.candidates("wode").first { it.word == "我的" }
        assertEquals(2, phrase.syllables.size)
        engine.learnPhrase(phrase.word, phrase.syllables)

        assertEquals(listOf("我的"), store.startsWith(intArrayOf(0, 1)).map { it.text })

        // The learned phrase is now the first candidate for the same keys.
        assertEquals("我的", engine.candidates("wode").first().word)
    }

    @Test
    fun existingDictionaryWordsAreNotRelearned() {
        val dictionary = KiboDictionary(
            syllables = listOf("ni", "hao"),
            entries = listOf(DictEntry("你好", intArrayOf(0, 1), 1000)),
        )
        val store = InMemoryUserPhrases()
        val engine = CandidateEngine(BuiltinSchemes.XIAOHE, dictionary, userPhrases = store)

        engine.learnPhrase("你好", intArrayOf(0, 1))
        assertTrue(store.startsWith(intArrayOf(0, 1)).isEmpty())
    }

    private class InMemoryUserPhrases : UserPhrases {
        private val entries = ArrayList<UserPhrase>()

        override fun startsWith(prefix: IntArray): List<UserPhrase> = entries.filter { phrase ->
            phrase.syllables.size >= prefix.size &&
                prefix.indices.all { phrase.syllables[it] == prefix[it] }
        }

        override fun record(text: String, syllables: IntArray) {
            val previous = entries.firstOrNull { it.text == text }
            entries.remove(previous)
            entries.add(UserPhrase(text, syllables.copyOf(), (previous?.count ?: 0) + 1))
        }
    }
}
