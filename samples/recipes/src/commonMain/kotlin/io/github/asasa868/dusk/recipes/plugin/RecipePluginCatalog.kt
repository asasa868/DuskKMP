/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 按宿主同意状态延迟创建定位、分享和支付服务。
 */
package io.github.asasa868.dusk.recipes.plugin

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey
import io.github.asasa868.dusk.core.plugin.InitStage
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessPolicy

/** 返回空值表示宿主拒绝定位或没有定位结果。 */
data class Coordinates(val latitude: Double, val longitude: Double)
enum class PaymentResult { CANCELLED, PENDING, FAILED }

/** 每次激活新建一个服务，调用以及释放均交给宿主提供的具体实现。 */
class RecipeService<I, O>(
    private val release: suspend () -> Unit = {},
    private val execute: suspend (I) -> O,
) : DuskService() {
    private var closed = false

    suspend fun invoke(input: I): O {
        ensureServiceActive()
        check(!closed) { "服务已经关闭" }
        return execute(input)
    }

    override suspend fun close() {
        if (closed) return
        closed = true
        release()
    }
}

typealias RecipeFactory<I, O> = suspend () -> RecipeService<I, O>

class DeferredRecipe<I, O>(name: String) : DuskPlugin<RecipeFactory<I, O>, RecipeService<I, O>> {
    override val key = ServiceKey<RecipeService<I, O>>(name)
    override val defaultStage = InitStage.DEFERRED
    override fun freeze(configuration: RecipeFactory<I, O>) = configuration
    override suspend fun create(context: DuskContext, configuration: RecipeFactory<I, O>) =
        ResourceBinding(configuration())
}

/** 分享传入正文，支付只传订单标识，最终支付状态由宿主向服务端核验。 */
class RecipeCatalog(
    private val locate: RecipeFactory<Unit, Coordinates?>,
    private val shareText: RecipeFactory<String, Boolean>,
    private val payOrder: RecipeFactory<String, PaymentResult>,
) {
    companion object {
        val location = DeferredRecipe<Unit, Coordinates?>("recipe.location")
        val share = DeferredRecipe<String, Boolean>("recipe.share")
        val payment = DeferredRecipe<String, PaymentResult>("recipe.pay")
    }

    fun register(plan: PluginPlan) {
        plan.install(location, locate)
        plan.install(share, shareText)
        plan.install(payment, payOrder)
        for (plugin in listOf(location, share, payment)) {
            plan.stage(plugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
    }
}
