package dev.serephus.kibo.core

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream

data class DictEntry(
    val word: String,
    val syllables: IntArray,
    val frequency: Int,
)

data class CandidateHit(
    val word: String,
    val score: Long,
    /** Pronunciation of [word]; used to see how much of the typed buffer it covers. */
    val syllables: IntArray,
)

/**
 * Offline dictionary. Entries are stored sorted by their syllable sequence.
 * Matching is a prefix search over that sequence, which naturally supports
 * both complete words and longer completions.
 */
class KiboDictionary(
    val syllables: List<String>,
    val entries: List<DictEntry>,
) {
    private val byFirstSyllable: Array<MutableList<DictEntry>> =
        Array(syllables.size) { mutableListOf() }

    init {
        for (entry in entries) {
            val first = entry.syllables.firstOrNull() ?: continue
            if (first in byFirstSyllable.indices) byFirstSyllable[first].add(entry)
        }
        for (list in byFirstSyllable) {
            list.sortWith(
                compareByDescending<DictEntry> { score(it, exact = it.syllables.size == 1) }
                    .thenBy { it.word },
            )
        }
    }

    fun candidate(prefix: IntArray, limit: Int): List<CandidateHit> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val found = LinkedHashMap<String, CandidateHit>()

        if (prefix.size == 1) {
            val list = byFirstSyllable.getOrNull(prefix[0]) ?: return emptyList()
            for (entry in list) {
                if (found.size >= limit * 3) break
                add(found, entry, prefix.size)
            }
        } else {
            var low = 0
            var high = entries.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (comparePrefix(entries[mid], prefix) < 0) low = mid + 1 else high = mid
            }
            var index = low
            var scanned = 0
            while (index < entries.size && scanned < MAX_SCAN) {
                val entry = entries[index]
                if (!startsWith(entry, prefix)) break
                add(found, entry, prefix.size)
                index++
                scanned++
            }
        }

        return found.values
            .sortedWith(compareByDescending<CandidateHit> { it.score }.thenBy { it.word })
            .take(limit)
    }

    /**
     * Entries whose syllable sequence is exactly [sequence]. Entries are sorted
     * lexicographically, so exact matches form the front of the lower-bound
     * range; longer completions follow and are skipped.
     */
    fun exact(sequence: IntArray): List<DictEntry> {
        if (sequence.isEmpty()) return emptyList()
        var low = 0
        var high = entries.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (comparePrefix(entries[mid], sequence) < 0) low = mid + 1 else high = mid
        }
        val result = ArrayList<DictEntry>(2)
        var index = low
        while (index < entries.size) {
            val entry = entries[index]
            if (!startsWith(entry, sequence)) break
            if (entry.syllables.size != sequence.size) break
            result.add(entry)
            index++
        }
        return result
    }

    private fun add(found: MutableMap<String, CandidateHit>, entry: DictEntry, prefixSize: Int) {
        val value = score(entry, exact = entry.syllables.size == prefixSize)
        val previous = found[entry.word]
        if (previous == null || value > previous.score) {
            found[entry.word] = CandidateHit(entry.word, value, entry.syllables)
        }
    }

    private fun score(entry: DictEntry, exact: Boolean): Long =
        entry.frequency.toLong() * if (exact) EXACT_MATCH_BONUS else 1L

    private fun startsWith(entry: DictEntry, prefix: IntArray): Boolean {
        if (entry.syllables.size < prefix.size) return false
        for (i in prefix.indices) if (entry.syllables[i] != prefix[i]) return false
        return true
    }

    private fun comparePrefix(entry: DictEntry, prefix: IntArray): Int {
        val common = minOf(entry.syllables.size, prefix.size)
        for (i in 0 until common) {
            val diff = entry.syllables[i].compareTo(prefix[i])
            if (diff != 0) return diff
        }
        return entry.syllables.size.compareTo(prefix.size)
    }

    companion object {
        private const val MAX_SCAN = 6000

        /**
         * Exact-length words should win over a longer completion of the same
         * prefix. This also keeps real words above composed homophones when the
         * candidate engine merges both lists.
         */
        private const val EXACT_MATCH_BONUS = 30L

        fun read(input: InputStream): KiboDictionary {
            DataInputStream(BufferedInputStream(input, 1 shl 16)).use { data ->
                val magic = ByteArray(4)
                data.readFully(magic)
                require(String(magic, Charsets.US_ASCII) == "KBD1") { "not a Kibo dictionary" }
                val syllableCount = data.readInt()
                require(syllableCount in 1..4096) { "bad syllable count" }
                val syllables = ArrayList<String>(syllableCount)
                repeat(syllableCount) {
                    val length = data.readUnsignedByte()
                    val bytes = ByteArray(length)
                    data.readFully(bytes)
                    syllables.add(String(bytes, Charsets.US_ASCII))
                }
                val entryCount = data.readInt()
                require(entryCount in 0..2_000_000) { "bad entry count" }
                val entries = ArrayList<DictEntry>(entryCount)
                repeat(entryCount) {
                    val wordLength = data.readUnsignedByte()
                    val wordBytes = ByteArray(wordLength)
                    data.readFully(wordBytes)
                    val word = String(wordBytes, Charsets.UTF_8)
                    val syllableTotal = data.readUnsignedByte()
                    val frequency = data.readInt()
                    val ids = IntArray(syllableTotal)
                    for (i in 0 until syllableTotal) ids[i] = data.readUnsignedShort()
                    entries.add(DictEntry(word, ids, frequency))
                }
                return KiboDictionary(syllables, entries)
            }
        }
    }
}
