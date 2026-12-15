/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:32"
 * @version 0.1.0-alpha01
 * @description 收到同步事件后通知前台宿主，未打开时保留持久队列。
 */
self.addEventListener('sync', event => {
    if (!event.tag.startsWith('dusk.')) return;
    event.waitUntil(self.clients.matchAll({type: 'window', includeUncontrolled: true}).then(clients => {
        for (const client of clients) client.postMessage({duskWork: event.tag.slice(5)});
    }));
});
