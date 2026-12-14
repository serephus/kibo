package dev.serephus.kibo.core

import android.content.Context

/** A phrase the user pieced together word by word and that we now remember. */
data class UserPhrase(
    val text: String,
    val syllables: IntArray,
    val count: Int,
)

/**
 * Store of phrases learned from actual typing. The engine consults it next to
 * the bundled dictionary, so a phrase assembled word by word becomes a normal
 * candidate the next time its pinyin is typed.
 */
interface UserPhrases {
    /** Learned phrases whose syllable sequence starts with [prefix]. */
    fun startsWith(prefix: IntArray): List<UserPhrase>

    /** Remember one more use of [text] pronounced as [syllables]. */
    fun record(text: String, syllables: IntArray)
}

/**
 * [UserPhrases] backed by a private preferences file. Syllables are persisted
 * as names rather than dictionary ids, so the store survives a rebuilt
 * dictionary.
 */
class UserPhraseStore(
    context: Context,
    private val dictionary: KiboDictionary,
) : UserPhrases {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val syllableIds: Map<String, Int> =
        dictionary.syllables.withIndex().associate { (id, syllable) -> syllable to id }

    private val entries = HashMap<String, UserPhrase>()
    private var byFirstSyllable: Map<Int, List<UserPhrase>> = emptyMap()

    init {
        load()
    }

    @Synchronized
    override fun startsWith(prefix: IntArray): List<UserPhrase> {
        if (prefix.isEmpty()) return emptyList()
        val bucket = byFirstSyllable[prefix[0]] ?: return emptyList()
        return bucket.filter { startsWith(it.syllables, prefix) }
    }

    @Synchronized
    override fun record(text: String, syllables: IntArray) {
        if (text.isEmpty() || syllables.isEmpty()) return
        if (syllables.any { it !in dictionary.syllables.indices }) return

        val count = (entries[text]?.count ?: 0) + 1
        entries[text] = UserPhrase(text, syllables.copyOf(), count)
        byFirstSyllable = index(entries.values)

        val names = syllables.joinToString(" ") { dictionary.syllables[it] }
        prefs.edit().putString(text, "$count|$names").apply()
    }

    private fun load() {
        for ((text, raw) in prefs.all) {
            if (raw !is String) continue
            val separator = raw.indexOf('|')
            if (separator <= 0) continue
            val count = raw.substring(0, separator).toIntOrNull() ?: continue
            val names = raw.substring(separator + 1).split(' ')
            if (names.isEmpty() || names.any { it.isEmpty() }) continue
            val syllables = IntArray(names.size)
            var valid = true
            for (index in names.indices) {
                val id = syllableIds[names[index]]
                if (id == null) {
                    valid = false
                    break
                }
                syllables[index] = id
            }
            if (valid) entries[text] = UserPhrase(text, syllables, count)
        }
        byFirstSyllable = index(entries.values)
    }

    private fun index(values: Collection<UserPhrase>): Map<Int, List<UserPhrase>> {
        val map = HashMap<Int, MutableList<UserPhrase>>()
        for (phrase in values) {
            if (phrase.syllables.isEmpty()) continue
            map.getOrPut(phrase.syllables[0]) { ArrayList(4) }.add(phrase)
        }
        return map
    }

    private fun startsWith(values: IntArray, prefix: IntArray): Boolean {
        if (values.size < prefix.size) return false
        for (index in prefix.indices) if (values[index] != prefix[index]) return false
        return true
    }

    private companion object {
        const val FILE = "kibo_user_phrases"
    }
}
