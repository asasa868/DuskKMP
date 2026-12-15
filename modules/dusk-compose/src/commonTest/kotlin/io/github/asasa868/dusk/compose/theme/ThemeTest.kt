/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:26"
 * @version 0.1.0-alpha01
 * @description 验证优先级、布局方向、主题跟随和重建恢复。
 */
package io.github.asasa868.dusk.compose.theme

import io.github.asasa868.dusk.core.MemoryKeyValueStore
import io.github.asasa868.dusk.core.system.resolveResource
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class ThemeTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun localeAndRestart() = runTest {
        val appearance = Appearance()
        assertTrue(appearance.isDark(true))
        assertFalse(appearance.isDark(false))
        appearance.setAppLocales(listOf("ar-EG", "fr", "AR-eg"))
        assertEquals("ع", appearance.appLocales.value.resolveResource(mapOf("fr" to "f", "ar" to "ع"), "?"))
        assertTrue(rtl(appearance.appLocales.value.first()))
        assertFalse(rtl("ar-Latn"))
        appearance.setThemeMode(ThemeMode.DARK)
        val store = MemoryKeyValueStore()
        val save = launch { appearance.persist(store) }
        runCurrent()
        save.cancelAndJoin()
        val restored = Appearance()
        restored.restore(store)
        assertEquals(listOf("ar-EG", "fr"), restored.appLocales.value)
        assertTrue(restored.isDark(false))
        restored.setThemeMode(ThemeMode.LIGHT)
        assertFalse(restored.isDark(true))
        restored.setLocale(null)
        assertTrue(restored.appLocales.value.isEmpty())
        assertFailsWith<IllegalArgumentException> { restored.setLocale("bad tag") }
        store.close()
    }
}
