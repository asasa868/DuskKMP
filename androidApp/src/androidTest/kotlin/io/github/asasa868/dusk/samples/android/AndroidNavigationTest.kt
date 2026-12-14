/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:43"
 * @version 0.1.0-alpha01
 * @description 在真实系统活动中检查链接、缓存、凭据和生物识别状态。
 */
package io.github.asasa868.dusk.samples.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.fragment.app.Fragment
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.asasa868.dusk.auth.DuskAuth
import io.github.asasa868.dusk.auth.biometric.*
import io.github.asasa868.dusk.auth.credential.platformCredentials
import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.navigation.*
import io.github.asasa868.dusk.navigation.config.*
import io.github.asasa868.dusk.navigation.deeplink.*
import io.github.asasa868.dusk.navigation.guard.*
import io.github.asasa868.dusk.navigation.payload.RouteResolution
import io.github.asasa868.dusk.navigation.route.DuskRoute.*
import io.github.asasa868.dusk.storage.plugin.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidNavigationTest {
    private fun probe(block: suspend CoroutineScope.(ProbeActivity) -> Unit) {
        ActivityScenario.launch(ProbeActivity::class.java).use { scenario ->
            lateinit var activity: ProbeActivity
            scenario.onActivity { activity = it }
            runBlocking(Dispatchers.Main) {
                try { block(activity) } finally { activity.events.close() }
            }
        }
    }

    @Test fun intentAndRestore() = probe { activity ->
        val storage = StorageRuntime(androidStorage(activity))
        val store = storage.store("m3")
        val rules = RouteConfig(1, listOf(RouteRule("home", deepLinks = listOf("dusk://home"))))
        val config = DuskNavigationConfig(links = listOf(DuskDeepLink("dusk://home") { Home }),
            resolver = DuskRouteConfigResolver(rules, { """{"version":2,"routes":[{"id":"home","deepLinks":["dusk://home"]}]}""" }, store, 1))
        val service = DuskNavigation(this, config)
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("dusk://home"))
            assertFalse(config.routers.handleIntent(intent))
            assertEquals(RouteOrigin.REMOTE, service.refreshRouteConfig().origin)
            val nav = service.controller()
            service.attach(nav)
            val id = nav.stack.value.single().id
            assertTrue(config.routers.handleIntent(intent))
            nav.finish(id, RouteResult(JsonPrimitive(1)))
            val restored = service.controller(nav.save())
            assertEquals(JsonPrimitive(1), restored.results(id).payload)
            assertNull(withTimeoutOrNull(100) { restored.results(id) })
            assertTrue(service.navigateByPayload("{") is RouteResolution.Ignored)
            store.close()
            val reopened = storage.store("m3")
            assertEquals(RouteOrigin.CACHE, DuskRouteConfigResolver(rules, { null }, reopened, 1).refresh().origin)
        } finally { service.close(); storage.close() }
    }

    @Test fun systemCredentials() = probe { activity ->
        val auth = DuskAuth(platformCredentials(activity))
        val type = CredentialType.PASSWORD
        val available = auth.availability(type)
        val result = withTimeout(60000) { auth.signIn(SignInRequest(type)) }
        val outcome = when (result) {
            is AuthResult.Password -> "PASSWORD"
            is AuthResult.Failure -> result.error.name
            AuthResult.Canceled -> "CANCELED"
            else -> error("返回了其他凭据类型")
        }
        Log.i("DuskM3", "credential=" + outcome + " passkey=" + auth.availability(CredentialType.PASSKEY).kind)
        if (Build.VERSION.SDK_INT < 28) assertEquals("UNSUPPORTED", outcome)
        else if (!available.available) assertEquals("NO_PROVIDER", outcome)
        else assertTrue(outcome in setOf("PASSWORD", "NO_CREDENTIAL", "NO_PROVIDER", "CANCELED"))
        auth.close()
    }

    @Test fun systemBiometrics() = probe { activity ->
        val owner = Fragment()
        activity.supportFragmentManager.beginTransaction().add(owner, "m3").commitNow()
        val service = platformBiometric(owner)
        val status = service.canAuthenticate()
        val result = withTimeout(60000) { service.authenticate(Prompt("验证身份")) }
        val outcome = when (result) {
            is BiometricResult.Failure -> result.error.name
            is BiometricResult.Success -> "SUCCESS"
            BiometricResult.Canceled -> "CANCELED"
        }
        Log.i("DuskM3", "biometric=" + outcome)
        if (!status.available) assertEquals(status.reason, outcome.lowercase())
        assertTrue(outcome in setOf("NOT_ENROLLED", "LOCKED", "PERMANENTLY_LOCKED", "UNSUPPORTED", "SUCCESS", "CANCELED", "SECURITY_UPDATE_REQUIRED"))
    }
}
