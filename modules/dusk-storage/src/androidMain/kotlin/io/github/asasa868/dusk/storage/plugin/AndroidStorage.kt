/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:53"
 * @version 0.1.0-alpha01
 * @description 独立的偏好仓使用应用私有目录，关闭时等待写入作用域结束。
 */
package io.github.asasa868.dusk.storage.plugin

import android.content.Context
import androidx.datastore.preferences.core.*
import io.github.asasa868.dusk.storage.keyvalue.Backend
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

public fun androidStorage(context: Context): StorageLocation {
    val root = File(context.applicationContext.noBackupFilesDir, "dusk").canonicalFile
    return StorageLocation({ File(root, "$it.v1.preferences_pb").canonicalPath }) { path ->
        object : Backend {
            val job = SupervisorJob()
            val prefs = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { File(path) }
            override suspend fun load(): Map<String, String> = prefs.data.first().asMap().entries.associate { it.key.name to it.value as String }
            override suspend fun save(values: Map<String, String>) {
                prefs.edit { snapshot ->
                    snapshot.clear()
                    values.forEach { (key, value) -> snapshot[stringPreferencesKey(key)] = value }
                }
            }
            override suspend fun close() { job.cancelAndJoin() }
        }
    }
}
