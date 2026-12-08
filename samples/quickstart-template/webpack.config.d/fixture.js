config.devServer = Object.assign({}, config.devServer, {
    host: '127.0.0.1',
    port: 8080,
    open: false,
    proxy: [{
        context: ['/v1/', '/metrics'],
        target: 'http://127.0.0.1:18891'
    }]
});
