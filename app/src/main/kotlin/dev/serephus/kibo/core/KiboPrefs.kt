package dev.serephus.kibo.core

import android.content.Context
import android.content.SharedPreferences

enum class CompactMode { AUTO, ALWAYS, NEVER }

object KiboPrefs {
    const val FILE = "kibo_settings"

    const val KEY_LAYOUT = "layout"
    const val KEY_SCHEME = "scheme"
    const val KEY_CUSTOM_SCHEME = "custom_scheme"
    const val KEY_CHINESE_PUNCTUATION = "chinese_punctuation"
    const val KEY_HAPTICS = "haptics"
    const val KEY_COMPACT = "compact"

    const val SCHEME_CUSTOM = "custom"

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun layout(context: Context): String =
        prefs(context).getString(KEY_LAYOUT, "qwerty") ?: "qwerty"

    fun setLayout(context: Context, preset: String) {
        prefs(context).edit().putString(KEY_LAYOUT, preset).apply()
    }

    fun schemeId(context: Context): String =
        prefs(context).getString(KEY_SCHEME, BuiltinSchemes.XIAOHE.id) ?: BuiltinSchemes.XIAOHE.id

    fun setSchemeId(context: Context, id: String) {
        prefs(context).edit().putString(KEY_SCHEME, id).apply()
    }

    fun scheme(context: Context): ShuangpinScheme {
        val id = schemeId(context)
        if (id == SCHEME_CUSTOM) {
            val saved = prefs(context).getString(KEY_CUSTOM_SCHEME, null)
            if (!saved.isNullOrBlank()) {
                return SchemeCodec.decode(saved, BuiltinSchemes.XIAOHE)
            }
            return BuiltinSchemes.XIAOHE
        }
        return BuiltinSchemes.byId(id) ?: BuiltinSchemes.XIAOHE
    }

    /** Returns the editable custom scheme, seeded from the current one when empty. */
    fun customScheme(context: Context): ShuangpinScheme {
        val saved = prefs(context).getString(KEY_CUSTOM_SCHEME, null)
        if (!saved.isNullOrBlank()) {
            return SchemeCodec.decode(saved, BuiltinSchemes.XIAOHE)
        }
        val seed = scheme(context)
        return seed.copy(id = SCHEME_CUSTOM, name = "Custom")
    }

    fun saveCustomScheme(context: Context, scheme: ShuangpinScheme) {
        prefs(context).edit()
            .putString(KEY_CUSTOM_SCHEME, SchemeCodec.encode(scheme))
            .putString(KEY_SCHEME, SCHEME_CUSTOM)
            .apply()
    }

    fun chinesePunctuation(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CHINESE_PUNCTUATION, true)

    fun setChinesePunctuation(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CHINESE_PUNCTUATION, enabled).apply()
    }

    fun haptics(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTICS, true)

    fun setHaptics(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTICS, enabled).apply()
    }

    fun compactMode(context: Context): CompactMode {
        val id = prefs(context).getString(KEY_COMPACT, CompactMode.AUTO.name) ?: CompactMode.AUTO.name
        return runCatching { CompactMode.valueOf(id) }.getOrDefault(CompactMode.AUTO)
    }

    fun setCompactMode(context: Context, mode: CompactMode) {
        prefs(context).edit().putString(KEY_COMPACT, mode.name).apply()
    }
}
