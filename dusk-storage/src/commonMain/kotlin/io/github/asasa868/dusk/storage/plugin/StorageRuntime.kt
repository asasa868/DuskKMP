/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:53"
 * @version 0.1.0-alpha01
 * @description 同一物理地址只打开一个后端，最后一个租约关闭时释放。
 */
package io.github.asasa868.dusk.storage.plugin

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.storage.keyvalue.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*

public class StorageLocation internal constructor(
    internal val address: (String) -> String, internal val open: suspend (String) -> Backend,
)
private class Entry(val store: SnapshotStore, var leases: Int = 0)
private val entries = mutableMapOf<String, Entry>()
private val registry = Mutex()

private class Lease(val address: String, val entry: Entry) : ObservableStore {
    val released = MutableStateFlow(false)
    private fun store(): SnapshotStore { check(!released.value); return entry.store }
    override val errors: Flow<DuskFailure> get() = store().errors
    override fun observe(key: String): Flow<String?> = store().observe(key).combine(released) { v, closed -> v to closed }
        .takeWhile { !it.second }.map { it.first }
    override suspend fun get(key: String): String? = store().get(key)
    override suspend fun put(key: String, value: String): Unit = store().put(key, value)
    override suspend fun remove(key: String): Unit = store().remove(key)
    override suspend fun clear(): Unit = store().clear()
    override suspend fun writeAll(values: Map<String, String>): Unit = store().writeAll(values)
    override suspend fun close(): Unit = withContext(NonCancellable) {
        registry.withLock {
            if (released.compareAndSet(false, true) && --entry.leases == 0) {
                entries.remove(address)
                entry.store.close()
            }
        }
    }
}

public class StorageRuntime(private val location: StorageLocation) : DuskService() {
    private val leases = mutableSetOf<Lease>()
    private var closed = false
    public suspend fun store(name: String): ObservableStore = registry.withLock {
        ensureServiceActive()
        check(!closed)
        require(name.matches(Regex("[a-z0-9][a-z0-9_-]{0,95}")))
        val path = location.address(name)
        val entry = entries.getOrPut(path) {
            val backend = location.open(path)
            try { Entry(SnapshotStore(backend, backend.load())) }
            catch (error: Throwable) { withContext(NonCancellable) { backend.close() }; throw error }
        }
        entry.leases++
        leases.removeAll { it.released.value }
        Lease(path, entry).also { leases.add(it) }
    }
    override suspend fun close(): Unit = withContext(NonCancellable) {
        val all = registry.withLock { closed = true; leases.toList().also { leases.clear() } }
        var failure: Throwable? = null
        for (lease in all) try { lease.close() } catch (error: Throwable) { failure = error }
        failure?.let { throw it }
        Unit
    }
}

public object StoragePlugin : DuskPlugin<StorageLocation, StorageRuntime> {
    override val key: ServiceKey<StorageRuntime> = ServiceKey("storage")
    override fun freeze(configuration: StorageLocation): StorageLocation = configuration
    override suspend fun create(context: DuskContext, configuration: StorageLocation): ResourceBinding<StorageRuntime> =
        ResourceBinding(StorageRuntime(configuration))
}
