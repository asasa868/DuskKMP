/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 只向系统安装器交付经二次验证的私有包。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*
import android.content.*
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

public class DuskUpdateFileProvider : FileProvider()
internal actual suspend fun verifyPackage(host: Any?, file: FileRef, info: DuskUpdateInfo): Outcome<VerifiedPackage> = withContext(Dispatchers.IO) {
    val context = host as Context
    val apk = file.requireHandle() as File
    require(info.platform == "android" && apk.parentFile == context.cacheDir.canonicalFile.resolve("update"))
    verifyBytes(apk, info)
    val archive = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: throw DuskUpdateException("invalid_archive")
    if (archive.packageName != info.packageName || info.packageName != context.packageName) throw DuskUpdateException("invalid_package")
    if (PackageInfoCompat.getLongVersionCode(archive) != info.versionCode) throw DuskUpdateException("invalid_version")
    Outcome.Value(VerifiedPackage(file, info))
}
internal actual fun launchPackage(host: Any?, pkg: VerifiedPackage): Outcome<LaunchState> {
    val context = host as Context
    if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
        return Outcome.Failure(DuskFailure("未获安装授权", "install_denied"))
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".dusk.update", pkg.file.requireHandle() as File)
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    return Outcome.Value(LaunchState.USER_CONFIRMATION)
}
