package io.github.asasa868.dusk.core.system

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.asasa868.dusk.core.plugin.*

/** 未传入上下文时只报告可确认的能力。 */
public actual fun platformCapabilities(): CapabilityProvider = CapabilityProvider { id, _ ->
    when (id) {
        "app", "logging", "crash" -> native
        "permission", "file" -> permissionRequired
        else -> unconfigured
    }
}

/** 每次查询都重新读取系统授权。 */
public fun androidCapabilities(context: Context): CapabilityProvider = CapabilityProvider { id, operation ->
    when (id) {
        "network" -> if (context.checkSelfPermission("android.permission.ACCESS_NETWORK_STATE") == PackageManager.PERMISSION_GRANTED) native else permissionRequired
        "page" -> if (context is androidx.activity.ComponentActivity) native else unconfigured
        "permission" -> if (operation == "settings") native else permissionRequired
        else -> platformCapabilities().status(id, operation)
    }
}

/** 为主进程和独立服务进程分别创建宿主。 */
public open class DuskApplication : Application() {
    public val duskHost: DuskHost by lazy {
        val process = runCatching {
            if (Build.VERSION.SDK_INT >= 28) getProcessName() else java.io.File("/proc/self/cmdline").readText().substringBefore(0.toChar())
        }.getOrNull()
        DuskHost(when {
            process.isNullOrBlank() -> ProcessRole.UNKNOWN
            process == applicationInfo.processName -> ProcessRole.MAIN
            else -> ProcessRole.SECONDARY
        })
    }
}
