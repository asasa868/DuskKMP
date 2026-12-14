/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:51"
 * @version 0.1.0-alpha01
 * @description 用原生接口工厂验证宿主注入及非法接口拒绝。
 */
package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.network.http.RetrofitFactory
import retrofit2.Retrofit
import kotlin.test.*

class AndroidClientTest {
    private interface Service
    @Test fun createService() {
        val factory = RetrofitFactory(Retrofit.Builder().baseUrl("https://example.invalid/").build())
        assertIs<Service>(factory.create(Service::class.java))
        assertFailsWith<IllegalArgumentException> { factory.create(String::class.java) }
    }
}
