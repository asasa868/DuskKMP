# 贡献指南

修改前先说明公开行为变化，并为公共契约补充跨平台测试。保持 dusk-core 与示例应用分离；公共 API、依赖或版本调整需同步更新 README 和兼容验证。

本地至少运行：

    ./gradlew :dusk-core:allTests :composeApp:jvmTest :composeApp:wasmJsBrowserTest
    ./gradlew :androidApp:assembleDebug

涉及 iOS 时另运行 :dusk-core:iosSimulatorArm64Test、framework 链接及 Xcode 模拟器构建；涉及 Web 时用支持 WasmGC 的浏览器验证按钮交互。报告问题时附平台、工具链版本、可复现命令和脱敏日志，不附令牌、签名材料或用户数据。
