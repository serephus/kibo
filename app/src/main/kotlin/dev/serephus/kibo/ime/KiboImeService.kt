package dev.serephus.kibo.ime

import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.view.WindowInsetsCompat
import dev.serephus.kibo.MainActivity
import dev.serephus.kibo.core.BuiltinSchemes
import dev.serephus.kibo.core.Candidate
import dev.serephus.kibo.core.CandidateEngine
import dev.serephus.kibo.core.CompactMode
import dev.serephus.kibo.core.DictionaryStore
import dev.serephus.kibo.core.KiboDictionary
import dev.serephus.kibo.core.KiboPrefs
import dev.serephus.kibo.core.ShuangpinScheme
import dev.serephus.kibo.core.UserFrequency
import dev.serephus.kibo.core.UserPhraseStore
import kotlin.math.max

class KiboImeService : InputMethodService(), KeyboardView.Listener {

    private lateinit var keyboardView: KeyboardView

    private val handler = Handler(Looper.getMainLooper())

    private var dictionary: KiboDictionary? = null
    private var engine: CandidateEngine? = null
    private lateinit var userFrequency: UserFrequency
    private var userPhrases: UserPhraseStore? = null

    private var scheme: ShuangpinScheme = BuiltinSchemes.XIAOHE
    private var preset: LayoutPreset = LayoutPreset.QWERTY
    private var chinese = true
    private var shift = false
    private var caps = false
    private var chinesePunctuation = true
    private var haptics = true
    private var compactMode = CompactMode.AUTO

    private val buffer = StringBuilder()
    private var candidates: List<Candidate> = emptyList()
    private var composing = false
    private var destroyed = false

    // Set while we replace part of the composing region ourselves. Selection
    // callbacks fired in the middle of that must not discard the leftover keys.
    private var updatingComposition = false
    private var compositionUpdate = 0

    // Text and pronunciation committed since the last buffer reset. When the
    // user finishes a word-by-word phrase this is fed back into the user
    // dictionary so the phrase can be picked directly next time.
    private val sessionText = StringBuilder()
    private val sessionSyllables = ArrayList<Int>()
    private var sessionSegments = 0

    private val preferencesListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            handler.post { applySettings() }
        }

    override fun onCreate() {
        super.onCreate()
        userFrequency = UserFrequency(this)
        readSettings()
        KiboPrefs.prefs(this).registerOnSharedPreferenceChangeListener(preferencesListener)
        DictionaryStore.load(this) { loaded ->
            handler.post {
                if (destroyed) return@post
                dictionary = loaded
                rebuildEngine()
            }
        }
    }

    override fun onCreateInputView(): View {
        val view = KeyboardView(this)
        view.listener = this
        view.setOnApplyWindowInsetsListener { _, insets ->
            val compat = WindowInsetsCompat.toWindowInsetsCompat(insets, view)
            val gesture = compat.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())
            view.bottomInsetPx = max(gesture.bottom, dp(3))
            insets
        }
        view.requestApplyInsets()
        keyboardView = view
        render()
        return view
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        if (!restarting) clearBuffer()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applySettings()
        if (::keyboardView.isInitialized) {
            val inputClass = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
            if (inputClass == InputType.TYPE_CLASS_NUMBER ||
                inputClass == InputType.TYPE_CLASS_PHONE ||
                inputClass == InputType.TYPE_CLASS_DATETIME
            ) {
                keyboardView.showSymbols()
            } else {
                keyboardView.resetToLetters()
            }
        }
    }

    override fun onFinishInput() {
        clearBuffer()
        super.onFinishInput()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::keyboardView.isInitialized) {
            keyboardView.requestLayout()
            keyboardView.invalidate()
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        destroyed = true
        KiboPrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(preferencesListener)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        // Committing part of a composition replaces the composing region for a
        // moment, which shows up here as "no composing text". Do not mistake
        // that for the editor cancelling the composition.
        if (!updatingComposition &&
            buffer.isNotEmpty() &&
            candidatesStart < 0 &&
            candidatesEnd < 0
        ) {
            clearBuffer()
        }
    }

    override fun onKey(action: KeyAction) {
        when (action) {
            is KeyAction.Letter -> handleLetter(action.char)
            is KeyAction.Text -> handleLiteral(action.text)
            KeyAction.Shift -> handleShift()
            KeyAction.Backspace -> handleBackspace()
            KeyAction.Enter -> handleEnter()
            KeyAction.Space -> handleSpace()
            KeyAction.Language -> handleLanguage()
            else -> Unit
        }
    }

    override fun onCandidate(candidate: Candidate) {
        commitCandidate(candidate)
    }

    override fun onStatusClick() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            putExtra(MainActivity.EXTRA_OPEN_SCHEME, true)
        }
        startActivity(intent)
    }

    private fun readSettings() {
        val newScheme = KiboPrefs.scheme(this)
        if (newScheme != scheme) {
            scheme = newScheme
            rebuildEngine()
        }
        preset = LayoutPreset.fromId(KiboPrefs.layout(this))
        chinesePunctuation = KiboPrefs.chinesePunctuation(this)
        haptics = KiboPrefs.haptics(this)
        compactMode = KiboPrefs.compactMode(this)
    }

    private fun applySettings() {
        readSettings()
        render()
    }

    private fun rebuildEngine() {
        val loaded = dictionary ?: return
        val phrases = userPhrases ?: UserPhraseStore(this, loaded).also { userPhrases = it }
        engine = CandidateEngine(scheme, loaded, userFrequency, phrases)
        refreshCandidates()
    }

    private fun handleLetter(char: Char) {
        if (chinese) {
            if (char == ';' && !scheme.usesSemicolon) {
                commitComposition()
                commitText(if (chinesePunctuation) "；" else ";")
                return
            }
            buffer.append(char)
            refreshCandidates()
        } else {
            val text = if (shift || caps) {
                char.uppercaseChar().toString()
            } else {
                char.toString()
            }
            commitText(text)
            if (shift && !caps) {
                shift = false
                render()
            }
        }
    }

    private fun handleLiteral(text: String) {
        commitComposition()
        commitText(text)
    }

    private fun handleShift() {
        if (chinese) {
            // In Chinese mode Shift is a quick way to type one Latin word.
            if (buffer.isNotEmpty()) commitComposition()
            chinese = false
            shift = true
            caps = false
        } else {
            when {
                caps -> {
                    caps = false
                    shift = false
                }

                shift -> caps = true
                else -> shift = true
            }
        }
        render()
    }

    private fun handleBackspace() {
        if (buffer.isNotEmpty()) {
            buffer.deleteCharAt(buffer.lastIndex)
            if (buffer.isEmpty()) resetSession()
            refreshCandidates()
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    private fun handleEnter() {
        if (buffer.isNotEmpty()) {
            // Enter is an escape hatch: commit exactly what was typed as Latin
            // instead of selecting the highlighted candidate.
            commitRawLetters()
            return
        }
        if (!sendDefaultEditorAction(true)) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun handleSpace() {
        if (buffer.isNotEmpty()) {
            commitFirstOrRaw()
        } else {
            commitText(" ")
        }
    }

    private fun handleLanguage() {
        if (buffer.isNotEmpty()) commitComposition()
        chinese = !chinese
        shift = false
        caps = false
        refreshCandidates()
    }

    private fun refreshCandidates() {
        val code = buffer.toString()
        candidates = if (chinese && code.isNotEmpty()) {
            engine?.candidates(code) ?: emptyList()
        } else {
            emptyList()
        }
        updateComposingText()
        render()
    }

    private fun updateComposingText() {
        val connection = currentInputConnection ?: return
        if (!chinese || buffer.isEmpty()) {
            // Replace any preedit with empty text before finishing, otherwise
            // the last visible pinyin character gets committed as real text.
            if (composing) {
                connection.setComposingText("", 1)
                composing = false
            }
            connection.finishComposingText()
            return
        }
        val display = engine?.displayPinyin(buffer.toString()) ?: buffer.toString()
        connection.setComposingText(display, 1)
        composing = true
    }

    private fun commitWord(word: String, learn: Boolean = true) {
        val connection = currentInputConnection
        val update = beginCompositionUpdate()
        try {
            if (connection != null) {
                connection.commitText(word, 1)
                connection.finishComposingText()
            }
            composing = false
            if (learn) userFrequency.record(word)
            buffer.clear()
            candidates = emptyList()
            resetSession()
            render()
        } finally {
            endCompositionUpdate(update)
        }
    }

    /**
     * Commit [candidate] and consume only the keys it covers. If the buffer is
     * not empty afterwards the leftover pinyin keeps composing, which is what
     * lets a phrase be finished one word at a time.
     */
    private fun commitCandidate(candidate: Candidate) {
        if (buffer.isEmpty()) return
        val connection = currentInputConnection
        val consumed = candidate.consumed.coerceIn(1, buffer.length)

        val update = beginCompositionUpdate()
        connection?.beginBatchEdit()
        try {
            connection?.commitText(candidate.word, 1)
            userFrequency.record(candidate.word)
            sessionText.append(candidate.word)
            for (id in candidate.syllables) sessionSyllables.add(id)
            sessionSegments++
            buffer.delete(0, consumed)

            if (buffer.isEmpty()) {
                composing = false
                connection?.finishComposingText()
                finishSession()
                candidates = emptyList()
                render()
            } else {
                // Install the leftover keys as the new composing text before
                // the batch ends, so the editor never observes a gap.
                refreshCandidates()
            }
        } finally {
            connection?.endBatchEdit()
            endCompositionUpdate(update)
        }
    }

    private fun beginCompositionUpdate(): Int {
        compositionUpdate++
        updatingComposition = true
        return compositionUpdate
    }

    private fun endCompositionUpdate(update: Int) {
        // Selection callbacks may arrive after the call returns; keep ignoring
        // them for the rest of this main-loop turn.
        handler.post {
            if (compositionUpdate == update) updatingComposition = false
        }
    }

    private fun commitRaw() {
        val code = buffer.toString()
        if (code.isEmpty()) return
        val text = engine?.displayPinyin(code) ?: code
        commitWord(text, learn = false)
    }

    /** Commit the literal key buffer, e.g. `wode` rather than 我的. */
    private fun commitRawLetters() {
        val letters = buffer.toString()
        if (letters.isEmpty()) return
        commitWord(letters, learn = false)
    }

    /** Space commits the highlighted candidate; a partial one keeps composing. */
    private fun commitFirstOrRaw() {
        if (buffer.isEmpty()) return
        val first = candidates.firstOrNull()
        if (first != null) {
            commitCandidate(first)
        } else {
            commitRaw()
        }
    }

    /**
     * Finish the whole composition at once, for punctuation and mode switches
     * where leaving keys behind would put them after the new text.
     */
    private fun commitComposition() {
        if (buffer.isEmpty()) return
        val full = candidates.firstOrNull { it.consumed >= buffer.length }
        if (full != null) {
            commitCandidate(full)
        } else {
            commitRaw()
        }
    }

    private fun finishSession() {
        val text = sessionText.toString()
        val syllables = sessionSyllables.toIntArray()
        if (sessionSegments > 0 && text.isNotEmpty() && syllables.isNotEmpty()) {
            engine?.learnPhrase(text, syllables)
        }
        resetSession()
    }

    private fun resetSession() {
        sessionText.setLength(0)
        sessionSyllables.clear()
        sessionSegments = 0
    }

    private fun commitText(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun clearBuffer() {
        val wasComposing = composing
        buffer.clear()
        candidates = emptyList()
        composing = false
        resetSession()
        if (::keyboardView.isInitialized) {
            val connection = currentInputConnection
            if (connection != null) {
                // Drop the preedit instead of committing the visible pinyin.
                if (wasComposing) connection.setComposingText("", 1)
                connection.finishComposingText()
            }
            render()
        }
    }

    private fun render() {
        if (!::keyboardView.isInitialized) return
        val code = buffer.toString()
        val preedit = if (chinese && code.isNotEmpty()) {
            engine?.displayPinyin(code) ?: code
        } else {
            ""
        }
        val status = if (chinese) {
            "${scheme.name} · 中"
        } else {
            "English · ${scheme.name}"
        }
        keyboardView.render(
            KeyboardUiState(
                preset = preset,
                chinese = chinese,
                shift = shift,
                caps = caps,
                chinesePunctuation = chinesePunctuation,
                haptics = haptics,
                compactMode = compactMode,
                candidates = candidates,
                preedit = preedit,
                status = status,
            ),
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
