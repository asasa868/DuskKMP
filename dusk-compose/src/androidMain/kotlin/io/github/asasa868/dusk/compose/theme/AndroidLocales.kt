/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:19"
 * @version 0.1.0-alpha01
 * @description 安卓十三起使用系统应用语言，旧版本提供局部资源上下文。
 */
package io.github.asasa868.dusk.compose.theme

import android.app.LocaleManager
import android.content.res.Configuration
import android.os.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*

@Composable internal actual fun PlatformLocales(tags: List<String>, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val desired = LocaleList.forLanguageTags(tags.joinToString(","))
    if (Build.VERSION.SDK_INT >= 33) {
        LaunchedEffect(context, tags) {
            val manager = context.getSystemService(LocaleManager::class.java)
            if (manager != null && manager.applicationLocales != desired) manager.applicationLocales = desired
        }
        content()
    } else {
        val current = LocalConfiguration.current
        val config = remember(current, tags) { Configuration(current).apply { if (tags.isNotEmpty()) setLocales(desired) } }
        val localized = remember(context, config) {
            val localizedResources = context.createConfigurationContext(config).resources
            // 保留原活动上下文链，权限与系统选图仍可找到结果注册表。
            object : android.content.ContextWrapper(context) {
                override fun getResources() = localizedResources
            }
        }
        CompositionLocalProvider(LocalContext provides localized, LocalConfiguration provides config, content = content)
    }
}
