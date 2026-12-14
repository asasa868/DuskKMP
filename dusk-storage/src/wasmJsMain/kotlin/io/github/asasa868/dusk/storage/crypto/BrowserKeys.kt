/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:56"
 * @version 0.1.0-alpha01
 * @description 以不可导出的密钥和随机向量执行浏览器认证加密。
 */
package io.github.asasa868.dusk.storage.crypto

import io.github.asasa868.dusk.core.KeyValueCipher
import kotlin.coroutines.*
import kotlin.js.JsAny

private fun openKey(alias: String, done: (JsAny) -> Unit, fail: () -> Unit): Unit = js("""
(async () => {
    try {
        const fresh = await crypto.subtle.generateKey({name:'AES-GCM',length:256}, false, ['encrypt','decrypt']);
        const req = indexedDB.open('dusk.keys.v1', 1);
        req.onupgradeneeded = () => req.result.createObjectStore('keys');
        req.onerror = fail;
        req.onsuccess = () => {
            const db = req.result;
            try {
                const tx = db.transaction('keys','readwrite');
                const store = tx.objectStore('keys');
                const read = store.get(alias);
                read.onsuccess = () => { if (!read.result) store.add(fresh,alias); };
                tx.onabort = fail;
                tx.oncomplete = () => {
                    const key = read.result || fresh;
                    if (key.extractable !== false || key.algorithm.name !== 'AES-GCM') fail(); else done(key);
                };
            } catch (_) { fail(); } finally { db.close(); }
        };
    } catch (_) { fail(); }
})()
""")
private fun crypt(secret: JsAny, aad: String, text: String, seal: Boolean, done: (String) -> Unit, fail: () -> Unit): Unit = js("""
(async () => {
    try {
        const encode = s => new TextEncoder().encode(s);
        const input = seal ? encode(text) : Uint8Array.from(atob(text), c => c.charCodeAt(0));
        const iv = seal ? crypto.getRandomValues(new Uint8Array(12)) : input.slice(0,12);
        const opts = {name:'AES-GCM',iv,additionalData:encode(aad)};
        if (seal) {
            const bytes = new Uint8Array(await crypto.subtle.encrypt(opts,secret,input));
            let data = String.fromCharCode(...iv);
            for (let i=0;i<bytes.length;i+=16384) data += String.fromCharCode(...bytes.subarray(i,i+16384));
            done(btoa(data));
        } else {
            done(new TextDecoder('utf-8',{fatal:true}).decode(await crypto.subtle.decrypt(opts,secret,input.slice(12))));
        }
    } catch (_) { fail(); }
})()
""")
public class BrowserKeys(private val namespace: String) : KeyProvider {
    override suspend fun cipher(name: String): KeyValueCipher {
        val secret = suspendCoroutine<JsAny> { c ->
            openKey("$namespace:$name", { c.resume(it) }, { c.resumeWithException(IllegalStateException("密钥不可用")) })
        }
        return object : KeyValueCipher {
            suspend fun apply(key: String, text: String, seal: Boolean) = suspendCoroutine<String> { c ->
                crypt(secret, key, text, seal, { c.resume(it) }, { c.resumeWithException(IllegalStateException("认证失败")) })
            }
            override suspend fun encrypt(key: String, plaintext: String): String = apply(key, plaintext, true)
            override suspend fun decrypt(key: String, ciphertext: String): String = apply(key, ciphertext, false)
        }
    }
}
