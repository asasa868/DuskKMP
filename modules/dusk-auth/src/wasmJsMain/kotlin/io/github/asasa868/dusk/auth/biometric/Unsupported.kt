/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:38"
 * @version 0.1.0-alpha01
 * @description 平台不能保证使用生物特征，明确返回不支持。
 */
package io.github.asasa868.dusk.auth.biometric

/** 无统一的生物识别保证。 */
public actual fun platformBiometric(host: Any?): DuskBiometric = UnsupportedBiometric
