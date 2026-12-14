/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 通过同源代理验证浏览器托管会话。
 */
config.proxies = Object.assign({}, config.proxies, {
    '/fixture/': 'http://127.0.0.1:18891/fixture/'
});
