/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:41"
 * @version 0.1.0-alpha01
 * @description 借用宿主配置的安卓接口工厂。
 */
package io.github.asasa868.dusk.network.http

import retrofit2.Retrofit

public class RetrofitFactory(private val retrofit: Retrofit) {
    public fun <T : Any> create(type: Class<T>): T = retrofit.create(type)
}
