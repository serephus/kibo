package dev.serephus.kibo.core

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * Supplies how often the user has picked a word, so the candidate order can
 * adapt to the way this particular person types.
 */
fun interface WordFrequency {
    fun count(word: String): Int
}

/**
 * One entry in the candidate bar.
 *
 * [consumed] is the number of key characters this candidate accounts for at the
 * front of the typed buffer. A full-buffer candidate consumes everything; a
 * word taken from a shorter prefix leaves the rest of the buffer composing, so
 * the user can finish a phrase one word at a time.
 */
data class Candidate(
    val word: String,
    val consumed: Int,
    val syllables: IntArray,
)

/**
 * Turns a Shuangpin key buffer into dictionary candidates for one scheme.
 *
 * Every syllable in the dictionary is encoded once per scheme. Typing two keys
 * then maps back to the set of syllables that can produce that code, and the
 * dictionary is searched for words whose syllable sequence starts with the
 * decoded chunks. A small dynamic-programming step also composes sentences from
 * several dictionary words, so `wode` can produce 我的 even when that phrase is
 * not itself a dictionary entry.
 *
 * The last chunk may also be a single key: `wod` is read as "wo" plus any
 * syllable starting with `d`, which yields 我的, 我对, 我等 and similar
 * candidates before the final key has been typed.
 *
 * Shorter prefixes of the buffer are included as well. Each candidate records
 * how many keys it covers, so the IME can commit 我 from `wode` and leave `de`
 * composing to finish the phrase one word at a time. Finished phrases are
 * remembered in the user dictionary and reappear as ordinary candidates.
 */
class CandidateEngine(
    val scheme: ShuangpinScheme,
    val dictionary: KiboDictionary,
    private val userFrequency: WordFrequency? = null,
    private val userPhrases: UserPhrases? = null,
) {
    private val codeToSyllables: Map<String, IntArray>
    private val firstKeyToSyllables: Map<Char, IntArray>
    private val syllableFrequency: IntArray = IntArray(dictionary.syllables.size)

    init {
        for (entry in dictionary.entries) {
            for (id in entry.syllables) {
                if (id in syllableFrequency.indices) syllableFrequency[id]++
            }
        }

        val byCode = HashMap<String, MutableList<Int>>(1024)
        val byFirstKey = HashMap<Char, MutableList<Int>>(32)
        dictionary.syllables.forEachIndexed { id, syllable ->
            for (code in scheme.encode(syllable)) {
                if (code.length != 2) continue
                byCode.getOrPut(code) { ArrayList(2) }.add(id)
                byFirstKey.getOrPut(code[0]) { ArrayList(16) }.add(id)
            }
        }
        codeToSyllables = byCode.mapValues { (_, ids) -> ids.ranked() }
        firstKeyToSyllables = byFirstKey.mapValues { (_, ids) -> ids.ranked() }
    }

    /** Common readings first, so the sequence cap keeps the useful branches. */
    private fun List<Int>.ranked(): IntArray = distinct()
        .sortedByDescending { syllableFrequency.getOrElse(it) { 0 } }
        .toIntArray()

    val usesSemicolon: Boolean get() = scheme.usesSemicolon

    fun candidates(buffer: String, limit: Int = 64): List<Candidate> {
        if (buffer.isEmpty() || limit <= 0) return emptyList()
        val options = decode(buffer) ?: return emptyList()

        // Direct dictionary hits and composed sentences share one score scale
        // (roughly "how often would this word occur"), so they interleave
        // instead of all direct words being listed before every composition.
        val merged = HashMap<String, Merged>(limit * 2)

        // The full buffer first (in score terms), then every shorter prefix
        // that ends on a syllable boundary, so a phrase that is not itself a
        // candidate can still be built word by word. A word found at several
        // prefixes keeps the score and covered keys of the longest one.
        val prefixSyllables = (buffer.length - 1) / 2
        for (length in prefixSyllables downTo 1) {
            val sequences = sequencesFor(options.subList(0, length), MAX_PREFIX_SEQUENCES)
            mergeSequences(sequences, options, buffer.length, merged, limit)
        }
        val full = sequencesFor(options, MAX_SEQUENCES)
        mergeSequences(full, options, buffer.length, merged, limit)

        return merged.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Merged>> { it.value.score }
                    .thenBy { it.key },
            )
            .take(limit)
            .map { Candidate(it.key, it.value.consumed, it.value.syllables) }
    }

    /**
     * Remember a phrase the user finished word by word, unless the bundled
     * dictionary already knows it under the same pronunciation.
     */
    fun learnPhrase(text: String, syllables: IntArray) {
        val store = userPhrases ?: return
        if (text.isEmpty() || syllables.isEmpty()) return
        if (dictionary.exact(syllables).any { it.word == text }) return
        store.record(text, syllables)
    }

    private fun sequencesFor(options: List<IntArray>, cap: Int): List<IntArray> {
        if (options.isEmpty()) return emptyList()
        val sequences = ArrayList<IntArray>(8)
        collectSequences(options, 0, IntArray(options.size), sequences, cap)
        return sequences
    }

    private fun mergeSequences(
        sequences: List<IntArray>,
        options: List<IntArray>,
        bufferLength: Int,
        merged: MutableMap<String, Merged>,
        limit: Int,
    ) {
        for (sequence in sequences) {
            for (hit in dictionary.candidate(sequence, limit * 2)) {
                val consumed = consumedFor(hit.syllables, options, bufferLength)
                add(merged, hit.word, hit.score.toDouble() + userBoost(hit.word), consumed, hit.syllables)
            }
            if (sequence.size >= 2) {
                for (hypothesis in composeSentences(sequence)) {
                    val consumed = min(bufferLength, sequence.size * 2)
                    add(
                        merged,
                        hypothesis.text,
                        hypothesis.rank + userBoost(hypothesis.text),
                        consumed,
                        sequence,
                    )
                }
            }
            for (phrase in userPhrases?.startsWith(sequence) ?: emptyList()) {
                val consumed = consumedFor(phrase.syllables, options, bufferLength)
                add(
                    merged,
                    phrase.text,
                    learnedScore(phrase.count) + userBoost(phrase.text),
                    consumed,
                    phrase.syllables,
                )
            }
        }
    }

    /**
     * How many typed keys a word accounts for. Syllables are compared against
     * the decoded chunks until one does not match, so a completion that predicts
     * syllables the user has already typed consumes those keys too instead of
     * leaving them behind to be typed again.
     */
    private fun consumedFor(syllables: IntArray, options: List<IntArray>, bufferLength: Int): Int {
        var consumed = 0
        val count = min(syllables.size, options.size)
        for (index in 0 until count) {
            if (!options[index].contains(syllables[index])) break
            consumed += if (index == options.size - 1 && bufferLength % 2 != 0) 1 else 2
        }
        return consumed
    }

    private fun add(
        merged: MutableMap<String, Merged>,
        word: String,
        score: Double,
        consumed: Int,
        syllables: IntArray,
    ) {
        if (word.isEmpty() || consumed <= 0) return
        // Reward candidates that account for more of the typed buffer. The
        // weight is per matched syllable, so an ordinary full word stays above
        // its own single-character prefix, while a wildly more common short
        // word can still win over an obscure longer one.
        val weighted = score * CHUNK_WEIGHT.pow(((consumed + 1) / 2).toDouble())
        val old = merged[word]
        if (old == null || weighted > old.score || (weighted == old.score && consumed > old.consumed)) {
            merged[word] = Merged(weighted, consumed, syllables)
        }
    }

    private fun learnedScore(count: Int): Double =
        LEARNED_BASE + count.coerceAtMost(MAX_USER_COUNT) * LEARNED_STEP

    private data class Merged(
        val score: Double,
        val consumed: Int,
        val syllables: IntArray,
    )

    /**
     * Syllables for each typed chunk. The buffer may end in one key, which is
     * matched against the first key of every syllable code.
     */
    private fun decode(buffer: String): List<IntArray>? {
        val options = ArrayList<IntArray>((buffer.length + 1) / 2)
        var index = 0
        while (index + 1 < buffer.length) {
            val ids = codeToSyllables[buffer.substring(index, index + 2)] ?: return null
            if (ids.isEmpty()) return null
            options.add(ids)
            index += 2
        }
        if (index < buffer.length) {
            val ids = firstKeyToSyllables[buffer[index]] ?: return null
            if (ids.isEmpty()) return null
            options.add(ids)
        }
        return options
    }

    private fun userBoost(word: String): Double {
        val count = userFrequency?.count(word) ?: 0
        if (count <= 0) return 0.0
        return count.coerceAtMost(MAX_USER_COUNT) * USER_BOOST
    }

    /**
     * Segment the full syllable sequence into dictionary words. This is what
     * lets `wo de` become 我的 even when 我的 itself is not a dictionary entry.
     * A per-word length bonus prefers real multi-syllable words (北京) over
     * character-by-character homophones (北经) without needing a full language
     * model.
     */
    private fun composeSentences(sequence: IntArray): List<Hypothesis> {
        val size = sequence.size
        if (size < 2) return emptyList()
        val best = Array(size + 1) { ArrayList<Hypothesis>(MAX_HYPOTHESES) }
        best[0].add(Hypothesis(0.0, "", 0.0, 0))

        for (index in 0 until size) {
            if (best[index].isEmpty()) continue
            val maxLength = min(MAX_WORD_SYLLABLES, size - index)
            for (length in 1..maxLength) {
                val entries = dictionary.exact(sequence.copyOfRange(index, index + length))
                if (entries.isEmpty()) continue
                val next = index + length
                for (entry in entries) {
                    if (entry.frequency <= 0) continue
                    if (length > 1 && entry.frequency < MIN_MULTI_SYLLABLE_FREQ) continue
                    val wordLog = ln(entry.frequency + 1.0)
                    val addition = wordLog + LENGTH_WEIGHT * (length - 1)
                    for (base in best[index]) {
                        addHypothesis(
                            best[next],
                            Hypothesis(
                                score = base.score + addition,
                                text = base.text + entry.word,
                                freqLogSum = base.freqLogSum + wordLog,
                                words = base.words + 1,
                            ),
                        )
                    }
                }
            }
        }

        return best[size]
            .sortedByDescending { it.score }
            .distinctBy { it.text }
            .take(MAX_COMPOSED)
    }

    private fun addHypothesis(list: MutableList<Hypothesis>, candidate: Hypothesis) {
        val existing = list.indexOfFirst { it.text == candidate.text }
        if (existing >= 0) {
            if (list[existing].score >= candidate.score) return
            list.removeAt(existing)
        }
        list.add(candidate)
        list.sortByDescending { it.score }
        if (list.size > MAX_HYPOTHESES) list.removeAt(list.lastIndex)
    }

    private data class Hypothesis(
        val score: Double,
        val text: String,
        val freqLogSum: Double,
        val words: Int,
    ) {
        /**
         * Geometric mean of the component word frequencies, with a penalty per
         * word boundary. This keeps a real dictionary word such as 我的 above a
         * composed homophone, while still placing 我对 above an obscure
         * dictionary word like 我党.
         */
        val rank: Double
            get() = if (words <= 0) {
                0.0
            } else {
                exp(freqLogSum / words) / COMPOSE_PENALTY.pow((words - 1).toDouble())
            }
    }

    /** Pinyin shown in the candidate bar / composing region. */
    fun displayPinyin(buffer: String): String {
        if (buffer.isEmpty()) return ""
        val result = StringBuilder()
        var index = 0
        while (index < buffer.length) {
            if (index + 1 >= buffer.length) {
                if (result.isNotEmpty()) result.append(' ')
                result.append(buffer.substring(index))
                break
            }
            val chunk = buffer.substring(index, index + 2)
            val ids = codeToSyllables[chunk]
            val syllable = ids
                ?.maxByOrNull { syllableFrequency.getOrElse(it) { 0 } }
                ?.let { dictionary.syllables[it] }
                ?: chunk
            if (result.isNotEmpty()) result.append(' ')
            result.append(prettySyllable(syllable))
            index += 2
        }
        return result.toString()
    }

    private fun prettySyllable(syllable: String): String {
        // lv / nve / lvan read much better as lü / nüe / lüan.
        if ((syllable.startsWith("n") || syllable.startsWith("l")) && 'v' in syllable) {
            return syllable.replace('v', 'ü')
        }
        return syllable
    }

    private fun collectSequences(
        options: List<IntArray>,
        index: Int,
        current: IntArray,
        output: MutableList<IntArray>,
        limit: Int,
    ) {
        if (output.size >= limit) return
        if (index == options.size) {
            output.add(current.copyOf())
            return
        }
        for (id in options[index]) {
            current[index] = id
            collectSequences(options, index + 1, current, output, limit)
            if (output.size >= limit) return
        }
    }

    companion object {
        private const val MAX_SEQUENCES = 96
        private const val MAX_PREFIX_SEQUENCES = 32
        private const val MAX_WORD_SYLLABLES = 4
        private const val MAX_HYPOTHESES = 6
        private const val MAX_COMPOSED = 8
        private const val MIN_MULTI_SYLLABLE_FREQ = 10
        private const val LENGTH_WEIGHT = 14.0
        private const val COMPOSE_PENALTY = 20.0
        private const val MAX_USER_COUNT = 20
        private const val USER_BOOST = 30_000_000.0

        /**
         * Multiplier per matched syllable. Keeps complete words ahead of the
         * single-character prefixes they are built from without making the
         * order strictly length-based.
         */
        private const val CHUNK_WEIGHT = 1000.0

        // A learned phrase should sit above ordinary dictionary words. The
        // highest bundled frequency is under a million, and exact matches are
        // multiplied by 30, so this clears that bar with a little headroom.
        private const val LEARNED_BASE = 40_000_000.0
        private const val LEARNED_STEP = 1_000_000.0
    }
}
