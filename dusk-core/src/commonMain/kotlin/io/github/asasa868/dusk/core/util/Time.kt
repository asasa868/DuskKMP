package io.github.asasa868.dusk.core.util

import io.github.asasa868.dusk.core.DuskEnvironment

/** 从宿主墙钟读取跨重启时间。 */
public fun DuskEnvironment.nowMillis(): Long = clock.now().toEpochMilliseconds()
