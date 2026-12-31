package com.jabka.phoneashost.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.jabka.phoneashost.R

private data class AppLanguage(val tag: String, val label: String)

private val supportedLanguages = listOf(
    AppLanguage("ru", "Русский"),
    AppLanguage("en", "English"),
    AppLanguage("zh", "中文"),
)

/**
 * Переключатель языка интерфейса через стандартный per-app language API
 * (AppCompatDelegate.setApplicationLocales) — применяется сразу, без
 * перезапуска приложения вручную; Activity пересоздаётся системой сама.
 */
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        Text(stringResourceCompat(R.string.settings_language_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResourceCompat(R.string.settings_language_hint), style = MaterialTheme.typography.bodySmall)

        supportedLanguages.forEach { lang ->
            Button(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                onClick = {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang.tag))
                },
            ) { Text(lang.label) }
        }
    }
}

@Composable
private fun stringResourceCompat(id: Int): String = androidx.compose.ui.res.stringResource(id)
