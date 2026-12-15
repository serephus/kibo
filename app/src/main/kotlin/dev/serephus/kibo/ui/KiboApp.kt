package dev.serephus.kibo.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.serephus.kibo.core.BuiltinSchemes
import dev.serephus.kibo.core.CompactMode
import dev.serephus.kibo.core.KiboPrefs
import dev.serephus.kibo.core.ShuangpinScheme
import dev.serephus.kibo.ime.KeyboardLayouts
import dev.serephus.kibo.ime.LayoutPreset

private enum class Screen { SETTINGS, CUSTOM }

private const val SCHEME_SECTION_ITEM = 6

@Composable
fun KiboApp(openSchemeSignal: Int = 0) {
    val context = LocalContext.current
    var screen by remember { mutableStateOf(Screen.SETTINGS) }
    var editorSeed by remember { mutableStateOf<ShuangpinScheme?>(null) }

    LaunchedEffect(openSchemeSignal) {
        if (openSchemeSignal > 0) screen = Screen.SETTINGS
    }

    var layout by remember { mutableStateOf(LayoutPreset.fromId(KiboPrefs.layout(context))) }
    var schemeId by remember { mutableStateOf(KiboPrefs.schemeId(context)) }
    var chinesePunctuation by remember { mutableStateOf(KiboPrefs.chinesePunctuation(context)) }
    var haptics by remember { mutableStateOf(KiboPrefs.haptics(context)) }
    var compactMode by remember { mutableStateOf(KiboPrefs.compactMode(context)) }

    var resumeTick by remember { mutableIntStateOf(0) }
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    val imeEnabled = remember(resumeTick) { isImeEnabled(context) }
    val imeSelected = remember(resumeTick) { isImeSelected(context) }

    BackHandler(enabled = screen == Screen.CUSTOM) {
        screen = Screen.SETTINGS
    }

    when (screen) {
        Screen.SETTINGS -> SettingsScreen(
            layout = layout,
            schemeId = schemeId,
            scheme = KiboPrefs.scheme(context),
            chinesePunctuation = chinesePunctuation,
            haptics = haptics,
            compactMode = compactMode,
            imeEnabled = imeEnabled,
            imeSelected = imeSelected,
            openSchemeSignal = openSchemeSignal,
            onEnableIme = {
                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            },
            onSelectIme = {
                val imm = context.getSystemService(InputMethodManager::class.java)
                imm?.showInputMethodPicker()
            },
            onLayout = {
                layout = it
                KiboPrefs.setLayout(context, it.id)
            },
            onScheme = {
                schemeId = it
                if (it == KiboPrefs.SCHEME_CUSTOM) {
                    KiboPrefs.saveCustomScheme(context, KiboPrefs.customScheme(context))
                } else {
                    KiboPrefs.setSchemeId(context, it)
                }
            },
            onCustomize = { seed ->
                editorSeed = seed.copy(id = KiboPrefs.SCHEME_CUSTOM, name = "Custom")
                screen = Screen.CUSTOM
            },
            onChinesePunctuation = {
                chinesePunctuation = it
                KiboPrefs.setChinesePunctuation(context, it)
            },
            onHaptics = {
                haptics = it
                KiboPrefs.setHaptics(context, it)
            },
            onCompactMode = {
                compactMode = it
                KiboPrefs.setCompactMode(context, it)
            },
        )

        Screen.CUSTOM -> CustomSchemeEditor(
            initial = editorSeed ?: KiboPrefs.customScheme(context),
            onBack = { screen = Screen.SETTINGS },
            onSave = { scheme ->
                KiboPrefs.saveCustomScheme(context, scheme)
                schemeId = KiboPrefs.SCHEME_CUSTOM
                screen = Screen.SETTINGS
            },
        )
    }
}

@Composable
private fun SettingsScreen(
    layout: LayoutPreset,
    schemeId: String,
    scheme: ShuangpinScheme,
    chinesePunctuation: Boolean,
    haptics: Boolean,
    compactMode: CompactMode,
    imeEnabled: Boolean,
    imeSelected: Boolean,
    openSchemeSignal: Int,
    onEnableIme: () -> Unit,
    onSelectIme: () -> Unit,
    onLayout: (LayoutPreset) -> Unit,
    onScheme: (String) -> Unit,
    onCustomize: (ShuangpinScheme) -> Unit,
    onChinesePunctuation: (Boolean) -> Unit,
    onHaptics: (Boolean) -> Unit,
    onCompactMode: (CompactMode) -> Unit,
) {
    val context = LocalContext.current
    var testText by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(openSchemeSignal) {
        if (openSchemeSignal > 0) {
            listState.animateScrollToItem(SCHEME_SECTION_ITEM)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text(
                    text = "Kibo",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Shuangpin keyboard with custom schemes",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SetupCard(
                imeEnabled = imeEnabled,
                imeSelected = imeSelected,
                onEnableIme = onEnableIme,
                onSelectIme = onSelectIme,
            )
        }

        item {
            SectionTitle("Try it")
            OutlinedTextField(
                value = testText,
                onValueChange = { testText = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                placeholder = { Text("Tap here and type. The keyboard works offline.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                shape = RoundedCornerShape(14.dp),
            )
        }

        item {
            SectionTitle("Keyboard layout")
            Text(
                text = "Every layout keeps the same four-row shape; only the letters move.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(LayoutPreset.entries) { preset ->
            LayoutOption(
                preset = preset,
                selected = layout == preset,
                onClick = { onLayout(preset) },
            )
        }

        item {
            Spacer(Modifier.height(2.dp))
            SectionTitle("Shuangpin scheme")
            Text(
                text = "Defaults are the standard key tables. A custom scheme can change every final and the zh/ch/sh keys.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(BuiltinSchemes.ALL) { item ->
            SchemeOption(
                title = item.name,
                subtitle = schemeSummary(item),
                selected = schemeId == item.id,
                onClick = { onScheme(item.id) },
            )
        }
        item {
            val custom = KiboPrefs.customScheme(context)
            SchemeOption(
                title = "Custom",
                subtitle = if (schemeId == KiboPrefs.SCHEME_CUSTOM) {
                    schemeSummary(scheme)
                } else {
                    "Build your own finals table"
                },
                selected = schemeId == KiboPrefs.SCHEME_CUSTOM,
                onClick = { onScheme(KiboPrefs.SCHEME_CUSTOM) },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onScheme(KiboPrefs.SCHEME_CUSTOM)
                        onCustomize(custom)
                    },
                ) {
                    Text("Edit custom")
                }
                TextButton(onClick = { onCustomize(KiboPrefs.scheme(context)) }) {
                    Text("Duplicate current")
                }
            }
        }

        item {
            Spacer(Modifier.height(2.dp))
            SectionTitle("Keyboard behaviour")
        }
        item {
            ToggleRow(
                title = "Chinese punctuation",
                subtitle = "Type ，。？！ instead of ,.?!",
                checked = chinesePunctuation,
                onCheckedChange = onChinesePunctuation,
            )
        }
        item {
            ToggleRow(
                title = "Vibration",
                subtitle = "Haptic feedback on key presses",
                checked = haptics,
                onCheckedChange = onHaptics,
            )
        }
        item {
            SectionTitle("Size")
            Text(
                text = "Auto switches to a shorter four-row layout on the Z Flip cover screen and other small windows.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompactMode.entries.forEach { mode ->
                    FilterChip(
                        selected = compactMode == mode,
                        onClick = { onCompactMode(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(2.dp))
            SectionTitle("Cover screen")
            Text(
                text = "On the Galaxy Z Flip cover screen, enable Kibo as the keyboard, then open an app that is allowed on the Flex Window. Kibo measures the available window and uses a compact layout automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item {
            SectionTitle("About")
            Text(
                text = "Everything runs offline. The app requests no network permission. Dictionary data comes from the MIT-licensed pinyin-data and phrase-pinyin-data projects, with word frequencies from jieba (MIT).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

private val CompactMode.label: String
    get() = when (this) {
        CompactMode.AUTO -> "Auto"
        CompactMode.ALWAYS -> "Always"
        CompactMode.NEVER -> "Never"
    }

private fun schemeSummary(scheme: ShuangpinScheme): String =
    "zh=${scheme.zhKey}  ch=${scheme.chKey}  sh=${scheme.shKey}  ·  ${scheme.finals.size} finals"

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SetupCard(
    imeEnabled: Boolean,
    imeSelected: Boolean,
    onEnableIme: () -> Unit,
    onSelectIme: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (imeEnabled && imeSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = when {
                    !imeEnabled -> "Kibo is not enabled yet"
                    !imeSelected -> "Kibo is enabled but not selected"
                    else -> "Kibo is ready"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (imeEnabled && imeSelected) {
                    "Long-press the space bar or tap the keyboard switcher to change input methods."
                } else {
                    "Enable Kibo in system settings, then select it as the current keyboard."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onEnableIme) {
                    Text(if (imeEnabled) "Keyboard settings" else "Enable Kibo")
                }
                OutlinedButton(onClick = onSelectIme, enabled = imeEnabled) {
                    Text("Select keyboard")
                }
            }
        }
    }
}

@Composable
private fun LayoutOption(
    preset: LayoutPreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(preset.label, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = previewRows(preset),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun previewRows(preset: LayoutPreset): String =
    KeyboardLayouts.letterPage(
        preset = preset,
        shift = false,
        caps = false,
        chinese = false,
        chinesePunctuation = false,
    ).rows.take(3).mapIndexed { index, row ->
        val keys = row.keys.joinToString(" ") { it.label }
        when (index) {
            0 -> keys
            1 -> " $keys"
            else -> "  $keys"
        }
    }.joinToString("\n")

@Composable
private fun SchemeOption(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun isImeEnabled(context: Context): Boolean {
    val imm = context.getSystemService(InputMethodManager::class.java) ?: return false
    return imm.enabledInputMethodList.any { it.packageName == context.packageName }
}

private fun Context.findActivity(): ComponentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is ComponentActivity) return current
        current = current.baseContext
    }
    return current as? ComponentActivity
}

private fun isImeSelected(context: Context): Boolean {
    val value = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.DEFAULT_INPUT_METHOD,
    ) ?: return false
    return value.startsWith(context.packageName)
}
