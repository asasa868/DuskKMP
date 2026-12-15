/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:53"
 * @version 0.1.0-alpha01
 * @description 通过宿主独立偏好域持久化版本化快照。
 */
package io.github.asasa868.dusk.storage.plugin

import io.github.asasa868.dusk.storage.keyvalue.Backend
import kotlinx.serialization.json.Json
import platform.Foundation.NSUserDefaults

public fun iosStorage(suite: String): StorageLocation {
    require(suite.isNotBlank())
    val defaults = NSUserDefaults(suiteName = suite)
    return StorageLocation({ "$suite.dusk.v1.$it" }) { key ->
        object : Backend {
            override suspend fun load(): Map<String, String> = defaults.stringForKey(key)?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty()
            override suspend fun save(values: Map<String, String>) { defaults.setObject(Json.encodeToString(values), forKey = key) }
            override suspend fun close() { defaults.synchronize() }
        }
    }
}
