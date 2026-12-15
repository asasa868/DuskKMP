package io.github.asasa868.dusk.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 字符串键值契约；不存在返回空值，后端失败与取消原样传播，不承诺跨进程事务。 */
public interface KeyValueStore : DuskResource {
    /** 获取一个键的值；键不能为空。 */
    public suspend fun get(key: String): String?
    /** 写入或覆盖一个键；正常返回时本后端的写入已经完成。 */
    public suspend fun put(key: String, value: String)
    /** 删除一个键，不存在时幂等。 */
    public suspend fun remove(key: String)
    /** 清空本实例管理的全部键。 */
    public suspend fun clear()
}

/** 实例隔离的内存存储，仅用于会话和测试；关闭清空数据，不写磁盘。 */
public class MemoryKeyValueStore : KeyValueStore {
    private val gate = Mutex()
    private val values = mutableMapOf<String, String>()
    private var closed = false

    private fun checkKey(key: String) { require(key.isNotBlank()) { "存储键不能为空" } }
    private fun checkOpen() { if (closed) throw DuskLifecycleException(DuskPhase.CLOSED) }

    override suspend fun get(key: String): String? = gate.withLock {
        checkOpen(); checkKey(key); values[key]
    }

    override suspend fun put(key: String, value: String): Unit = gate.withLock {
        checkOpen(); checkKey(key); values[key] = value
    }

    override suspend fun remove(key: String): Unit = gate.withLock {
        checkOpen(); checkKey(key); values.remove(key)
    }

    override suspend fun clear(): Unit = gate.withLock { checkOpen(); values.clear() }

    override suspend fun close(): Unit = gate.withLock { closed = true; values.clear() }
}

/** 宿主提供的认证加密边界；应以存储键作为关联数据，并自行管理平台密钥与密文版本。 */
public interface KeyValueCipher {
    /** 返回可存储的密文文本；禁止返回明文或在失败时降级。 */
    public suspend fun encrypt(key: String, plaintext: String): String
    /** 验证并解密密文，认证失败必须抛异常；禁止回退读取明文。 */
    public suspend fun decrypt(key: String, ciphertext: String): String
}

/** 值加密装饰器，不隐藏键名；算法、密钥和持久化能力由显式注入的宿主实现负责。 */
public class EncryptedKeyValueStore(
    private val delegate: KeyValueStore,
    private val cipher: KeyValueCipher,
    private val ownership: ResourceOwnership = ResourceOwnership.BORROWED,
    private val namespace: String = "dusk",
) : KeyValueStore {
    private val gate = Mutex()
    private val managedKeys = mutableSetOf<String>()
    private var closed = false

    init {
        require(namespace.isNotBlank() && ':' !in namespace) { "命名空间不能为空白或包含冒号" }
    }

    private fun checkOpen() { if (closed) throw DuskLifecycleException(DuskPhase.CLOSED) }
    private fun checkKey(key: String) { require(key.isNotBlank() && ':' !in key) { "存储键不能为空白或包含冒号" } }
    private fun storageKey(key: String): String = namespace + ":" + key

    override suspend fun get(key: String): String? = gate.withLock {
        checkOpen(); checkKey(key)
        val storageKey = storageKey(key)
        delegate.get(storageKey)?.also { managedKeys += storageKey }?.let { cipher.decrypt(storageKey, it) }
    }

    override suspend fun put(key: String, value: String): Unit = gate.withLock {
        checkOpen(); checkKey(key)
        val storageKey = storageKey(key)
        delegate.put(storageKey, cipher.encrypt(storageKey, value))
        managedKeys += storageKey
    }

    override suspend fun remove(key: String): Unit = gate.withLock {
        checkOpen(); checkKey(key)
        val storageKey = storageKey(key)
        delegate.remove(storageKey)
        managedKeys -= storageKey
    }

    override suspend fun clear(): Unit = gate.withLock {
        checkOpen()
        if (ownership == ResourceOwnership.OWNED) delegate.clear()
        else managedKeys.toList().forEach { delegate.remove(it) }
        managedKeys.clear()
    }

    override suspend fun close(): Unit = gate.withLock {
        if (!closed) {
            closed = true
            if (ownership == ResourceOwnership.OWNED) delegate.close()
        }
    }
}

