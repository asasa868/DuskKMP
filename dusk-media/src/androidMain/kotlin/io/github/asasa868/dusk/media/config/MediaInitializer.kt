/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 初始化进程上下文，允许传入宿主管理的网络客户端。
 */
package io.github.asasa868.dusk.media.config

import android.content.Context
import androidx.startup.Initializer
import okhttp3.OkHttpClient

internal lateinit var app: Context
public class MediaInitializer : Initializer<Context> {
    override fun create(context: Context): Context = context.applicationContext.also { app = it }
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
public class BorrowedOkHttp(public val client: OkHttpClient) : MediaTransport
