/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:38"
 * @version 0.1.0-alpha01
 * @description 统一生物识别和仅限内存的密码学对象。
 */
package io.github.asasa868.dusk.auth.biometric

import io.github.asasa868.dusk.core.system.*

/** 密码学句柄只传给原生系统，不进入可恢复状态。 */
public class Prompt(public val title: String, public val cancel: String = "取消", public val crypto: Any? = null) {
    init { require(title.isNotBlank() && cancel.isNotBlank()) }
}

/** 区分设备不可用、用户状态与临时错误。 */
public enum class BiometricError { UNSUPPORTED, NO_HOST, NOT_ENROLLED, LOCKED, PERMANENTLY_LOCKED, SECURITY_UPDATE_REQUIRED, FAILED }

/** 仅在系统成功回调时交付授权后的句柄。 */
public sealed interface BiometricResult {
    public class Success(public val crypto: Any?) : BiometricResult
    public data object Canceled : BiometricResult
    public data class Failure(public val error: BiometricError) : BiometricResult
}

/** 只承诺生物特征认证，不混用设备口令。 */
public interface DuskBiometric {
    /** 查询当前设备、宿主和录入状态。 */
    public fun canAuthenticate(): Availability
    /** 发起认证并随调用者取消。 */
    public suspend fun authenticate(prompt: Prompt): BiometricResult
}

/** 安卓传入当前页面片段，其他平台使用系统上下文。 */
public expect fun platformBiometric(host: Any? = null): DuskBiometric

internal fun BiometricError.availability(): Availability = Availability(
    if (this == BiometricError.UNSUPPORTED) AvailabilityKind.UNSUPPORTED else AvailabilityKind.NOT_CONFIGURED,
    name.lowercase(),
)

internal object UnsupportedBiometric : DuskBiometric {
    override fun canAuthenticate(): Availability = BiometricError.UNSUPPORTED.availability()
    override suspend fun authenticate(prompt: Prompt): BiometricResult = BiometricResult.Failure(BiometricError.UNSUPPORTED)
}
