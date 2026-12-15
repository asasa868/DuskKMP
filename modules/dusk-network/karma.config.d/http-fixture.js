config.proxies = Object.assign({}, config.proxies, {
    '/v1/': 'http://127.0.0.1:18891/v1/'
});
