/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页文件选择、下载与暗色协同钩子，由宿主注入具体实现。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.file.FileRef

/** 一次文件选择请求。 */
public data class FileRequest(
    public val acceptTypes: List<String> = emptyList(),
    public val allowMultiple: Boolean = false,
)

/** 一次下载请求。 */
public data class DownloadRequest(
    public val url: String,
    public val userAgent: String? = null,
    public val contentDisposition: String? = null,
    public val mimeType: String? = null,
    public val contentLength: Long = -1L,
)

/** 网页容器协同钩子。 */
public interface WebHooks {
    /** 处理文件选择请求；未提供实现时返回不支持并取消系统选择。 */
    public fun chooseFile(req: FileRequest): Outcome<FileRef> =
        Outcome.Unsupported("webview.file", "未提供文件选择实现")

    /** 收到下载请求。 */
    public fun onDownload(req: DownloadRequest): Unit {}

    /** 暗色状态变化。 */
    public fun onDarkMode(dark: Boolean): Unit {}
}

/** 以回调实现的默认钩子集合。 */
public class DuskWebViewHooks(
    private val chooser: (FileRequest) -> Outcome<FileRef> = { Outcome.Unsupported("webview.file", "未提供文件选择实现") },
    private val downloader: (DownloadRequest) -> Unit = {},
    private val dark: (Boolean) -> Unit = {},
) : WebHooks {
    override fun chooseFile(req: FileRequest): Outcome<FileRef> = chooser(req)
    override fun onDownload(req: DownloadRequest): Unit { downloader(req) }
    override fun onDarkMode(dark: Boolean): Unit { this.dark(dark) }
}
