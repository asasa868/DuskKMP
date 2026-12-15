/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:19"
 * @version 0.1.0-alpha01
 * @description 主题、语言资源链和布局方向在当前组合内生效。
 */
package io.github.asasa868.dusk.compose.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.LayoutDirection
import io.github.asasa868.dusk.core.system.*

public typealias Appearance = DuskAppearanceController
public typealias ThemeMode = DuskThemeMode
public val LocalAppLocales: ProvidableCompositionLocal<List<String>> = compositionLocalOf { emptyList() }

internal fun rtl(tag: String): Boolean {
    val parts = tag.lowercase().split('-')
    val script = parts.drop(1).firstOrNull { it.length == 4 }
    return if (script != null) script in setOf("arab", "hebr", "thaa", "nkoo", "syrc", "adlm")
        else parts.first() in setOf("ar", "he", "fa", "ur", "ps", "dv", "yi", "ug", "sd", "ckb")
}

@Composable public fun DuskAppTheme(appearance: Appearance = remember { Appearance() }, content: @Composable () -> Unit) {
    val tags by appearance.appLocales.collectAsState()
    val mode by appearance.themeMode.collectAsState()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val chain = (tags + Locale.current.toLanguageTag()).distinct()
    val direction = if (tags.isEmpty()) LocalLayoutDirection.current else if (rtl(tags.first())) LayoutDirection.Rtl else LayoutDirection.Ltr
    PlatformLocales(tags) {
        CompositionLocalProvider(LocalAppLocales provides chain, LocalLayoutDirection provides direction) {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme(), content = content)
        }
    }
}

@Composable internal expect fun PlatformLocales(tags: List<String>, content: @Composable () -> Unit)
