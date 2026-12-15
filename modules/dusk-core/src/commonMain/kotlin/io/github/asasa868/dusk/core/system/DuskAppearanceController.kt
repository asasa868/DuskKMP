/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:19"
 * @version 0.1.0-alpha01
 * @description 按应用语言优先级选择资源，并通过宿主键值仓恢复显示偏好。
 */
package io.github.asasa868.dusk.core.system

import io.github.asasa868.dusk.core.KeyValueStore
import kotlinx.coroutines.flow.*

public enum class DuskThemeMode { SYSTEM, LIGHT, DARK }

public class DuskAppearanceController {
    private val locales = MutableStateFlow(emptyList<String>())
    private val theme = MutableStateFlow(DuskThemeMode.SYSTEM)
    public val appLocales: StateFlow<List<String>> = locales.asStateFlow()
    public val themeMode: StateFlow<DuskThemeMode> = theme.asStateFlow()

    public fun setLocale(tag: String?): Unit = setAppLocales(listOfNotNull(tag))
    public fun setAppLocales(tags: List<String>) {
        require(tags.all { it.matches(Regex("[a-zA-Z]{2,8}(-[a-zA-Z0-9]{1,8})*")) })
        locales.value = tags.distinctBy { it.lowercase() }
    }
    public fun setThemeMode(mode: DuskThemeMode) { theme.value = mode }
    public fun isDark(system: Boolean): Boolean = when (theme.value) {
        DuskThemeMode.SYSTEM -> system
        DuskThemeMode.DARK -> true
        DuskThemeMode.LIGHT -> false
    }
    public suspend fun restore(store: KeyValueStore) {
        val saved = store.get("appearance")?.split(',') ?: return
        val mode = DuskThemeMode.entries.find { it.name == saved.first() } ?: return
        if (runCatching { setAppLocales(saved.drop(1)) }.isSuccess) setThemeMode(mode)
    }
    public suspend fun persist(store: KeyValueStore) {
        combine(theme, locales) { mode, tags -> (listOf(mode.name) + tags).joinToString(",") }
            .collect { store.put("appearance", it) }
    }
}

/** 同一优先级先精确匹配，再尝试基础语言。 */
public fun List<String>.resolveResource(resources: Map<String, String>, fallback: String): String {
    for (tag in this) {
        var candidate = tag
        while (candidate.isNotEmpty()) {
            resources.entries.firstOrNull { it.key.equals(candidate, true) }?.let { return it.value }
            candidate = candidate.substringBeforeLast('-', "")
        }
    }
    return fallback
}
