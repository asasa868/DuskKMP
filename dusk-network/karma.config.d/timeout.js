// 百次顺序请求在托管 CI 上会超过 Mocha 默认的 2000ms 单测超时；只放宽等待时间，不改变任何断言。
config.client = Object.assign({}, config.client, {
    mocha: Object.assign({}, (config.client && config.client.mocha) || {}, { timeout: 60000 })
});
