package io.github.asasa868.dusk.core.system

import java.awt.GraphicsEnvironment
import java.net.NetworkInterface

/** 查询桌面图形环境和网络适配器。 */
public actual fun platformCapabilities(): CapabilityProvider = CapabilityProvider { id, operation ->
    when (id) {
        "network" -> if (runCatching { NetworkInterface.getNetworkInterfaces() != null }.getOrDefault(false)) substitute else unsupported
        "app", "page" -> if (operation == "memoryTrim" || GraphicsEnvironment.isHeadless()) unsupported else substitute
        "permission" -> if (operation in listOf("readFile", "writeFile") && !GraphicsEnvironment.isHeadless()) permissionRequired else unsupported
        "file" -> permissionRequired
        "logging", "crash" -> native
        else -> unconfigured
    }
}
