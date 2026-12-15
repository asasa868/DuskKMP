/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:38"
 * @version 0.1.0-alpha01
 * @description 既检查能力也检查调用结果。
 */
package io.github.asasa868.dusk.auth.biometric

import io.github.asasa868.dusk.core.system.AvailabilityKind
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class UnsupportedTest {
    @Test fun unsupported() = runTest {
        val service = platformBiometric()
        assertEquals(AvailabilityKind.UNSUPPORTED, service.canAuthenticate().kind)
        assertEquals(BiometricResult.Failure(BiometricError.UNSUPPORTED), service.authenticate(Prompt("验证")))
    }
}
