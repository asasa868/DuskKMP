package io.github.asasa868.dusk.core.di

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 以键对象区分类型，标签和作用域只用于诊断与清理。 */
public class BindingKey<T : Any>(public val name: String, public val scope: String = "root", public val tag: String = "") {
    init { require(name.isNotBlank() && scope.isNotBlank()) }
}
/** 绑定创建方式。 */
public enum class BindingKind { SINGLETON, LAZY, FACTORY }
/** 不公开实例和工厂的登记摘要。 */
public data class BindingSnapshot(val name: String, val scope: String, val tag: String, val kind: BindingKind)

/** 宿主独享的业务容器，与插件依赖图隔离。 */
public class DuskDI {
    private class Binding(val kind: BindingKind, val provide: () -> Any)
    private val bindings = MutableStateFlow<Map<BindingKey<*>, Binding>>(emptyMap())

    private fun register(key: BindingKey<*>, binding: Binding) {
        bindings.update { current ->
            require(current.keys.none { it.name == key.name && it.scope == key.scope && it.tag == key.tag }) { "重复绑定" }
            current + (key to binding)
        }
    }

    /** 登记外部提供的单例。 */
    public fun <T : Any> put(key: BindingKey<T>, value: T) { register(key, Binding(BindingKind.SINGLETON) { value }) }

    /** 首次读取时创建单例。 */
    public fun <T : Any> lazyPut(key: BindingKey<T>, factory: () -> T) {
        val instance by lazy(factory)
        register(key, Binding(BindingKind.LAZY) { instance })
    }

    /** 每次查找执行一次工厂。 */
    public fun <T : Any> factory(key: BindingKey<T>, factory: () -> T) { register(key, Binding(BindingKind.FACTORY, factory)) }

    /** 按类型化键查找，缺失时抛错。 */
    public fun <T : Any> find(key: BindingKey<T>): T = checkNotNull(findOrNull(key)) { "未绑定" }

    /** 缺失时返回空值，工厂异常向外传播。 */
    @Suppress("UNCHECKED_CAST")
    public fun <T : Any> findOrNull(key: BindingKey<T>): T? = bindings.value[key]?.provide?.invoke() as T?

    /** 解除单个绑定。 */
    public fun remove(key: BindingKey<*>): Boolean {
        while (true) {
            val current = bindings.value
            if (key !in current) return false
            if (bindings.compareAndSet(current, current - key)) return true
        }
    }

    /** 只解除指定作用域的绑定。 */
    public fun clearScope(id: String) { bindings.update { current -> current.filterKeys { it.scope != id } } }
    /** 清空当前容器。 */
    public fun clearAll() { bindings.value = emptyMap() }
    /** 读取登记信息，不触发惰性创建。 */
    public fun snapshot(): List<BindingSnapshot> = bindings.value.map { (k, v) -> BindingSnapshot(k.name, k.scope, k.tag, v.kind) }
}
