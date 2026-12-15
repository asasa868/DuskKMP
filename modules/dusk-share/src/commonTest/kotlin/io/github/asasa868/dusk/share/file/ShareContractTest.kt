/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 核对平台行为、边界和拒绝原因。
 */
package io.github.asasa868.dusk.share.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ShareContractTest {
    @Test fun rejectEmpty() = runTest {
        assertIs<Outcome.Failure>(DuskShare().send(emptyList(), "text/plain"))
        assertIs<Outcome.Unsupported>(DuskShare().revoke(ShareGrant()))
    }
}
