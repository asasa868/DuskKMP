/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 按目标平台选择版本清单，检查失败和空结果分开返回。
 */
package io.github.asasa868.dusk.update.source

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
public data class DuskUpdateInfo(
    val platform: String, val versionCode: Long, val url: String, val length: Long, val sha256: String,
    val packageName: String = "",
) {
    init { require(platform.isNotBlank() && versionCode > 0 && length >= 0 && sha256.matches(Regex("[a-fA-F0-9]{64}"))) }
}
public fun interface DuskUpdateSource { public suspend fun check(): DuskUpdateInfo? }
public fun interface DuskUpdateDownloader { public suspend fun download(info: DuskUpdateInfo): Outcome<FileRef> }
public class ManifestSource(
    private val client: HttpClient, private val url: String, private val platform: String, private val current: Long,
) : DuskUpdateSource {
    override suspend fun check(): DuskUpdateInfo? {
        val response = client.get(url)
        check(response.status.value == 200)
        return Json.decodeFromString<List<DuskUpdateInfo>>(response.bodyAsText())
            .filter { it.platform == platform && it.versionCode > current }.maxByOrNull { it.versionCode }
    }
}
