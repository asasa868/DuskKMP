/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页推送服务工作线程：展示通知、分发点击到页面，并在订阅变化后回传后端。
 */
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()));

let backendUrl = null;

self.addEventListener('message', event => {
    const data = event.data || {};
    if (data.type === 'dusk.config') {
        backendUrl = data.backendUrl || backendUrl;
    } else if (data.type === 'dusk.click') {
        event.waitUntil(deliverClick(data.clickUri || '', data.channelId || 'browser'));
    }
});

function normalizePayload(raw) {
    if (!raw) return {};
    if (typeof raw === 'string') {
        try { return JSON.parse(raw); } catch (_) { return { body: raw }; }
    }
    return raw;
}

self.addEventListener('push', event => {
    const payload = normalizePayload(event.data ? event.data.text() : '');
    const notification = payload.notification || {};
    const data = Object.assign({}, payload.data || {});
    if (payload.clickUri && !data.clickUri) data.clickUri = payload.clickUri;
    const title = payload.title || notification.title || 'DuskKMP';
    const options = {
        body: payload.body || notification.body || '',
        data: {
            clickUri: String(data.clickUri || ''),
            channelId: String(payload.channelId || 'browser')
        }
    };
    event.waitUntil(self.registration.showNotification(title, options));
});

self.addEventListener('notificationclick', event => {
    event.notification.close();
    const info = event.notification.data || {};
    event.waitUntil(deliverClick(String(info.clickUri || ''), String(info.channelId || 'browser')));
});

async function deliverClick(clickUri, channelId) {
    const clientList = await self.clients.matchAll({type: 'window', includeUncontrolled: true});
    const target = clientList.find(client => client.focused) || clientList[0];
    if (target) {
        target.postMessage({duskPushClick: clickUri, channelId});
        if (typeof target.focus === 'function') await target.focus();
        return;
    }
    if (clickUri) {
        const opened = await self.clients.openWindow(clickUri);
        if (opened) opened.postMessage({duskPushClick: clickUri, channelId});
    }
}

self.addEventListener('pushsubscriptionchange', event => {
    event.waitUntil((async () => {
        try {
            const old = event.oldSubscription;
            if (!old || !old.options || !old.options.applicationServerKey) return;
            const fresh = await self.registration.pushManager.subscribe({
                userVisibleOnly: true,
                applicationServerKey: old.options.applicationServerKey
            });
            const target = backendUrl || '/fixture/push/subscribe';
            await fetch(target, {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify(fresh.toJSON())
            });
        } catch (_) {}
    })());
});
