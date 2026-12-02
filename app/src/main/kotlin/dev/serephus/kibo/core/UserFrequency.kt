package dev.serephus.kibo.core

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers which candidates the user actually picks. Selection counts are
 * stored in a separate preferences file and feed back into the candidate order,
 * so a word picked once comes back near the top the next time its pinyin is
 * typed. Nothing leaves the device.
 */
class UserFrequency(context: Context) : WordFrequency {
    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val counts = ConcurrentHashMap<String, Int>()

    init {
        for ((word, value) in prefs.all) {
            if (value is Int && value > 0) counts[word] = value
        }
    }

    override fun count(word: String): Int = counts[word] ?: 0

    fun record(word: String) {
        if (word.isEmpty()) return
        val next = ((counts[word] ?: 0) + 1).coerceAtMost(MAX_COUNT)
        counts[word] = next
        prefs.edit().putInt(word, next).apply()
    }

    private companion object {
        const val FILE = "kibo_user_frequency"
        const val MAX_COUNT = 40
    }
}
