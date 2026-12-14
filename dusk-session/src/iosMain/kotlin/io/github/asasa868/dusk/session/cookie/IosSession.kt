/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 将宿主提供的钥匙串加密器绑定到独立偏好域，只接受主机限定会话。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.storage.crypto.*
import io.github.asasa868.dusk.storage.plugin.*

internal actual val browserManaged: Boolean = false
internal actual fun managed(path: String): Outcome<ManagedSession> =
    Outcome.Unsupported("session.managed", "当前宿主使用应用加密仓")

// 暂未接入公共后缀表，拒绝扩大主机作用域。
internal actual fun allowedDomain(domain: String): Boolean = false

/** 使用独立偏好域与宿主钥匙串，调用方关闭会话后关闭运行时。 */
public fun iosSession(runtime: StorageRuntime, keychain: KeyProvider): DuskSession =
    DuskSession(SecureStores(runtime), keychain)
