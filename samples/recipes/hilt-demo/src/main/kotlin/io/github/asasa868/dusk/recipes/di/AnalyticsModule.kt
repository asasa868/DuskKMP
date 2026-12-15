/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 通过两个集合绑定向共享分发器注入本地计数和偏好存储渠道。
 */
package io.github.asasa868.dusk.recipes.di

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CounterSink @Inject constructor() : AnalyticsSink {
    private val count = AtomicInteger()
    val total: Int get() = count.get()
    override val name = "counter"
    override fun track(event: String) { count.incrementAndGet() }
}

class PreferencesSink @Inject constructor(@ApplicationContext context: Context) : AnalyticsSink {
    private val preferences = context.getSharedPreferences("recipes", Context.MODE_PRIVATE)
    override val name = "preferences"
    override fun track(event: String) {
        preferences.edit().putString("last_event", event).apply()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AnalyticsModule {
    @Binds @IntoSet
    abstract fun counter(sink: CounterSink): AnalyticsSink

    @Binds @IntoSet
    abstract fun preferences(sink: PreferencesSink): AnalyticsSink

    companion object {
        @Provides @Singleton
        fun registry(sinks: Set<@JvmSuppressWildcards AnalyticsSink>): AnalyticsRegistry = AnalyticsRegistry(sinks)
    }
}
