/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:30"
 * @version 0.1.0-alpha01
 * @description 调试面板展示的只读依赖注入绑定摘要，不含实例与工厂。
 */
package io.github.asasa868.dusk.debug.di

import io.github.asasa868.dusk.core.di.BindingKind

/** 绑定名称、作用域、标签与创建方式。 */
public data class DuskDIBinding(
    public val name: String,
    public val scope: String,
    public val tag: String,
    public val kind: BindingKind,
)

/** 兼容方案草案中的短名称。 */
public typealias BindingInfo = DuskDIBinding
