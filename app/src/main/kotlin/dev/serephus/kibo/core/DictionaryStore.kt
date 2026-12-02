package dev.serephus.kibo.core

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/** Process-wide lazy dictionary holder; the IME and the settings screen share it. */
object DictionaryStore {
    @Volatile
    private var cached: KiboDictionary? = null

    private val loading = AtomicBoolean(false)

    fun peek(): KiboDictionary? = cached

    fun load(context: Context, onReady: (KiboDictionary?) -> Unit = {}) {
        cached?.let {
            onReady(it)
            return
        }
        if (!loading.compareAndSet(false, true)) return
        val app = context.applicationContext
        Thread({
            val result = runCatching {
                app.assets.open("kibo_dict.bin").use { KiboDictionary.read(it) }
            }.getOrNull()
            cached = result
            loading.set(false)
            if (result != null) {
                onReady(result)
            }
        }, "kibo-dictionary").apply { isDaemon = true }.start()
    }
}
