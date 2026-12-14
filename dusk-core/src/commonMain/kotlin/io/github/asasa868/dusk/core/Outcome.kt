package io.github.asasa868.dusk.core

/** 可恢复失败与平台缺失分别处理，协程取消不封装。 */
public sealed interface Outcome<out T> {
    /** 成功值。 */
    public data class Value<T>(val value: T) : Outcome<T>
    /** 平台缺少指定操作的实现。 */
    public data class Unsupported(val capability: String, val reason: String) : Outcome<Nothing> {
        public val failure: DuskFailure = DuskFailure(reason, "platform_unsupported", FailureCategory.PLATFORM_UNSUPPORTED, capability)
    }
    /** 真实操作失败。 */
    public data class Failure(val failure: DuskFailure) : Outcome<Nothing>
}
