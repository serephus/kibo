package dev.serephus.kibo.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.serephus.kibo.core.BuiltinSchemes
import dev.serephus.kibo.core.PINYIN_FINAL_LABELS
import dev.serephus.kibo.core.PINYIN_FINALS
import dev.serephus.kibo.core.SchemeAliases
import dev.serephus.kibo.core.ShuangpinScheme
import dev.serephus.kibo.core.ZeroInitialMode

private val FINAL_GROUPS = listOf(
    "Simple" to listOf("a", "o", "e", "i", "u", "v"),
    "Compound" to listOf("ai", "ei", "ao", "ou", "an", "en", "ang", "eng", "er", "ong"),
    "i- finals" to listOf("ia", "ie", "iao", "iu", "ian", "in", "iang", "ing", "iong"),
    "u- finals" to listOf("ua", "uo", "uai", "ui", "uan", "un", "uang"),
    "ü finals" to listOf("ve", "van", "vn", "ue"),
)

@Composable
fun CustomSchemeEditor(
    initial: ShuangpinScheme,
    onBack: () -> Unit,
    onSave: (ShuangpinScheme) -> Unit,
) {
    val finals = remember(initial) {
        mutableStateMapOf<String, String>().apply {
            PINYIN_FINALS.forEach { finalKey ->
                put(finalKey, initial.finals[finalKey]?.toString() ?: "")
            }
        }
    }
    var name by remember(initial) { mutableStateOf(initial.name.ifBlank { "Custom" }) }
    var zh by remember(initial) { mutableStateOf(initial.zhKey.toString()) }
    var ch by remember(initial) { mutableStateOf(initial.chKey.toString()) }
    var sh by remember(initial) { mutableStateOf(initial.shKey.toString()) }
    var zero by remember(initial) { mutableStateOf(initial.zeroInitial) }
    var showErrors by remember { mutableStateOf(false) }

    fun applyPreset(preset: ShuangpinScheme) {
        PINYIN_FINALS.forEach { finalKey ->
            finals[finalKey] = preset.finals[finalKey]?.toString() ?: ""
        }
        zh = preset.zhKey.toString()
        ch = preset.chKey.toString()
        sh = preset.shKey.toString()
        zero = preset.zeroInitial
        showErrors = false
    }

    fun buildScheme(): ShuangpinScheme? {
        val finalMap = LinkedHashMap<String, Char>()
        for (finalKey in PINYIN_FINALS) {
            val value = finals[finalKey].orEmpty()
            if (value.length != 1 || !value[0].isSchemeKey()) return null
            finalMap[finalKey] = value[0]
        }
        if (zh.length != 1 || !zh[0].isSchemeKey()) return null
        if (ch.length != 1 || !ch[0].isSchemeKey()) return null
        if (sh.length != 1 || !sh[0].isSchemeKey()) return null
        return ShuangpinScheme(
            id = "custom",
            name = name.ifBlank { "Custom" },
            zhKey = zh[0],
            chKey = ch[0],
            shKey = sh[0],
            finals = finalMap,
            zeroInitial = zero,
            aliases = SchemeAliases(),
        )
    }

    val built = buildScheme()
    val valid = built != null
    val preview = built?.let { schemePreview(it) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("← Back") }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        val scheme = buildScheme()
                        if (scheme == null) showErrors = true else onSave(scheme)
                    },
                ) {
                    Text("Save")
                }
            }
        }

        item {
            Column {
                Text(
                    "Custom Shuangpin",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Every final gets one key. The keyboard provides a-z and ; (home row).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(28) },
                label = { Text("Scheme name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("Preview", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = preview ?: "Fill every field to see the codes.",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        color = if (valid) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
        }

        item {
            Text("Initials", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InitialField("zh", zh) { zh = it }
                InitialField("ch", ch) { ch = it }
                InitialField("sh", sh) { sh = it }
            }
        }

        item {
            Text("Zero initial", style = MaterialTheme.typography.titleMedium)
            Text(
                text = when (zero) {
                    ZeroInitialMode.DOUBLE_FIRST -> "a → aa, ai → a + final key (小鹤 / 自然码 style)"
                    ZeroInitialMode.O_PREFIX -> "a → oa, ai → o + final key (微软 / 搜狗 / 紫光 / ABC style)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = zero == ZeroInitialMode.DOUBLE_FIRST,
                    onClick = { zero = ZeroInitialMode.DOUBLE_FIRST },
                    label = { Text("Double first") },
                )
                FilterChip(
                    selected = zero == ZeroInitialMode.O_PREFIX,
                    onClick = { zero = ZeroInitialMode.O_PREFIX },
                    label = { Text("o + final") },
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { applyPreset(BuiltinSchemes.XIAOHE) }) {
                    Text("Load Xiaohe")
                }
                OutlinedButton(onClick = { applyPreset(BuiltinSchemes.MSPY) }) {
                    Text("Load Microsoft")
                }
            }
        }

        FINAL_GROUPS.forEach { (title, keys) ->
            item {
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            keys.chunked(5).forEach { chunk ->
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        chunk.forEach { finalKey ->
                            FinalField(
                                finalKey = finalKey,
                                value = finals[finalKey].orEmpty(),
                                onChange = { finals[finalKey] = it },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(5 - chunk.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        if (showErrors && !valid) {
            item {
                Text(
                    "Every final and initial needs exactly one key from a-z or ;.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        item {
            Button(
                onClick = {
                    val scheme = buildScheme()
                    if (scheme == null) showErrors = true else onSave(scheme)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save custom scheme")
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun InitialField(label: String, value: String, onChange: (String) -> Unit) {
    Column(Modifier.width(82.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(cleanKey(it)) },
            label = { Text(label) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
        )
    }
}

@Composable
private fun FinalField(
    finalKey: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = PINYIN_FINAL_LABELS[finalKey] ?: finalKey,
            fontSize = 10.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(cleanKey(it)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(9.dp),
        )
    }
}

private fun cleanKey(value: String): String {
    val char = value.lastOrNull()?.lowercaseChar() ?: return ""
    return if (char.isSchemeKey()) char.toString() else ""
}

private fun Char.isSchemeKey(): Boolean = this in 'a'..'z' || this == ';'

private fun schemePreview(scheme: ShuangpinScheme): String {
    fun code(syllable: String): String = scheme.encode(syllable).firstOrNull() ?: "?"
    return buildString {
        append("你好 → ").append(code("ni")).append(' ').append(code("hao")).append('\n')
        append("双拼 → ").append(code("shuang")).append(' ').append(code("pin")).append('\n')
        append("星星 → ").append(code("xing")).append(' ').append(code("xing"))
    }
}
