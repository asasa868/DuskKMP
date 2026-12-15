/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:34"
 * @version 0.1.0-alpha01
 * @description 认证结果避免在默认文本中输出凭据。
 */
package io.github.asasa868.dusk.auth.model

/** 不合并不同类型的可用性。 */
public enum class CredentialType { PASSWORD, PASSKEY }

/** 公钥请求由业务服务器签发，框架不生成挑战。 */
public class SignInRequest(public val type: CredentialType, public val requestJson: String? = null)

/** 用户取消与协程被取消分别处理。 */
public enum class AuthError { NO_PROVIDER, NO_CREDENTIAL, SECURITY_UPDATE_REQUIRED, UNSUPPORTED, INVALID_REQUEST, FAILED }

/** 成功值仍需由业务服务验证，禁止写入日志。 */
public sealed interface AuthResult {
    public class Password(public val id: String, public val password: String) : AuthResult
    public class Passkey(public val assertionJson: String) : AuthResult
    public class AuthorizationCode(public val code: String) : AuthResult
    public data object Canceled : AuthResult
    public data class Failure(public val error: AuthError) : AuthResult
}
