/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对主机许可交集、外开无桥、桥接转 R05 与结果回传分支。
 */
package io.github.asasa868.dusk.navigation.h5

import androidx.compose.runtime.Composable
import io.github.asasa868.dusk.core.Outcome
import kotlin.test.*

class H5DestinationTest {
    private class FakeHost(
        override val localHosts: Set<String>,
        override val remoteHosts: Set<String>?,
        private val open: Outcome<Unit> = Outcome.Value(Unit),
        private val navigate: Boolean = true,
        private val finish: Boolean = true,
    ) : WebHost {
        val navigated = mutableListOf<String>()
        val finished = mutableListOf<Pair<String, String>>()
        val outcomes = mutableListOf<DuskH5Outcome>()
        var externalCalls = 0
        var contentCalls = 0
        override fun navigateByPayload(payload: String): Boolean { navigated += payload; return navigate }
        override fun finish(key: String, payload: String): Boolean { finished += key to payload; return finish }
        override fun openExternal(url: String): Outcome<Unit> { externalCalls++; return open }
        @Composable override fun WebContent(url: String, policy: ExternalPolicy, allowedHosts: Set<String>, bridge: DuskH5Bridge) { contentCalls++ }
        override fun onOutcome(outcome: DuskH5Outcome) { outcomes += outcome }
    }

    private val route = DuskH5Route("https://a.example.com/page", ExternalPolicy.BLOCK)

    @Test fun intersectHosts() {
        assertEquals(setOf("b.example.com"), DuskH5Access.effectiveHosts(setOf("a.example.com", "b.example.com"), setOf("B.Example.com", "c.example.com")))
        assertEquals(setOf("a.example.com"), DuskH5Access.effectiveHosts(setOf("A.example.com"), null))
        assertTrue(DuskH5Access.effectiveHosts(setOf("a.example.com"), emptySet()).isEmpty())
        assertTrue(DuskH5Access.effectiveHosts(setOf("bad host"), null).isEmpty())
        assertEquals(DuskH5Decision.BLOCKED, DuskH5Access.decide("http://a.example.com/x", ExternalPolicy.OPEN_EXTERNAL, setOf("a.example.com")))
        assertEquals(DuskH5Decision.BLOCKED, DuskH5Access.decide("file:///etc/passwd", ExternalPolicy.OPEN_EXTERNAL, setOf("a.example.com")))
        assertEquals(DuskH5Decision.OPEN_EXTERNAL, DuskH5Access.decide("https://other.example.com/x", ExternalPolicy.OPEN_EXTERNAL, setOf("a.example.com")))
        assertEquals(DuskH5Decision.ALLOW, DuskH5Access.decide(route.url, ExternalPolicy.BLOCK, setOf("a.example.com")))
    }

    @Test fun externalOpenHasNoBridgeAndRecordsResult() {
        val failed = Outcome.Failure(io.github.asasa868.dusk.core.DuskFailure("外部浏览器已禁用", "external_browser_disabled"))
        val host = FakeHost(setOf("a.example.com"), null, open = failed)
        val externalRoute = DuskH5Route("https://other.example.com/x", ExternalPolicy.OPEN_EXTERNAL)
        val session = DuskH5Session(externalRoute, host)
        assertEquals(DuskH5Decision.OPEN_EXTERNAL, session.decision)
        assertNull(session.bridge())
        val outcome = session.dispatch()
        assertEquals(DuskH5Outcome.ExternalOpened(externalRoute.url, failed), outcome)
        assertEquals(1, host.externalCalls)
        assertEquals(listOf(outcome), host.outcomes)
        assertTrue(host.navigated.isEmpty() && host.finished.isEmpty())
    }

    @Test fun blockedRouteIsRejected() {
        val host = FakeHost(setOf("a.example.com"), setOf("b.example.com"))
        val session = DuskH5Session(route, host)
        assertEquals(DuskH5Decision.BLOCKED, session.decision)
        assertNull(session.bridge())
        assertEquals(DuskH5Outcome.Blocked(route.url), session.dispatch())
        assertEquals(0, host.externalCalls)
    }

    @Test fun allowedBridgeNavigatesAndFinishesThroughR05() {
        val host = FakeHost(setOf("a.example.com"), setOf("a.example.com"))
        val session = DuskH5Session(route, host)
        assertEquals(DuskH5Decision.ALLOW, session.decision)
        val bridge = assertNotNull(session.bridge())
        assertNull(session.dispatch())
        assertEquals("""{"ok":true}""", bridge.handleMessage(DuskH5Bridge.MESSAGE_NAVIGATE, """{"page":"detail"}"""))
        assertEquals(listOf("""{"page":"detail"}"""), host.navigated)
        assertEquals("""{"ok":true}""", bridge.handleMessage(DuskH5Bridge.MESSAGE_FINISH, """{"key":"entry-1","payload":"ok"}"""))
        assertEquals(listOf("entry-1" to "ok"), host.finished)
        assertTrue(host.outcomes.any { it is DuskH5Outcome.Bridged && it.accepted })
        assertTrue(host.outcomes.any { it is DuskH5Outcome.Finished && it.accepted })
        val ignored = DuskH5Bridge(host::navigateByPayload, host::finish, host::onOutcome)
        assertEquals("""{"ok":false}""", ignored.handleMessage(DuskH5Bridge.MESSAGE_FINISH, "not-json"))
        assertEquals("""{"ok":false}""", ignored.handleMessage("unknown", "x"))
        assertEquals("""{"ok":false}""", ignored.handleMessage(DuskH5Bridge.MESSAGE_NAVIGATE, null))
        assertTrue(host.outcomes.count { it is DuskH5Outcome.Ignored } == 3)
        val rejecting = FakeHost(setOf("a.example.com"), null, navigate = false, finish = false)
        val deny = DuskH5Bridge(rejecting::navigateByPayload, rejecting::finish, rejecting::onOutcome)
        assertEquals("""{"ok":false}""", deny.handleMessage(DuskH5Bridge.MESSAGE_NAVIGATE, "{}"))
        assertEquals("""{"ok":false}""", deny.handleMessage(DuskH5Bridge.MESSAGE_FINISH, """{"key":"k"}"""))
        assertTrue(rejecting.outcomes.filterIsInstance<DuskH5Outcome.Bridged>().single().accepted == false)
        assertTrue(rejecting.outcomes.filterIsInstance<DuskH5Outcome.Finished>().single().accepted == false)
    }
}
