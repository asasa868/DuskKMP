package io.github.asasa868.dusk.core

import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 框架只取消自己创建的作用域；宿主创建的线程池由宿主确定性释放。 */
class DispatcherOwnershipTest {
    @Test
    fun borrowedExecutorSurvivesRuntimeCloseAndHostReleasesAllThreads() = runBlocking {
        val executor = Executors.newSingleThreadExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            val runtime = Dusk.create(DuskEnvironment(dispatchers = DuskDispatchers(dispatcher)))

            runtime.close()

            assertFalse(executor.isShutdown)
            assertEquals(42, withContext(dispatcher) { 42 })
        } finally {
            dispatcher.close()
        }
        assertTrue(executor.isShutdown)
        assertTrue(executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS))
    }
}
