package io.github.asasa868.dusk.samples.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.core.AsyncState
import io.github.asasa868.dusk.compose.collectAsDuskState
import kotlinx.coroutines.launch

@Composable
public fun App() {
    val scope = rememberCoroutineScope()
    val presenter = remember { DemoPresenter(scope) }
    val state by presenter.state.collectAsDuskState()

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("DuskKMP 状态与异步任务", style = MaterialTheme.typography.headlineMedium)
                Text("同一套共享契约驱动 Android、iOS、Desktop 与 Wasm 浏览器示例。")
                Text("当前状态：${stateLabel(state.request)}")
                Text("请求次数：${state.attempts}")

                when (val request = state.request) {
                    is AsyncState.Success -> {
                        Text(request.value.name, style = MaterialTheme.typography.titleLarge)
                        Text(request.value.detail)
                    }
                    is AsyncState.Failure -> Text(request.error.message)
                    else -> Unit
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { presenter.dispatch(DemoAction.Load) } }) {
                        Text("加载成功")
                    }
                    Button(onClick = { scope.launch { presenter.dispatch(DemoAction.Fail) } }) {
                        Text("模拟失败")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { presenter.dispatch(DemoAction.Retry) } }) {
                        Text("重试")
                    }
                    OutlinedButton(onClick = { scope.launch { presenter.dispatch(DemoAction.Cancel) } }) {
                        Text("取消")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("演示数据来自延时仓库；失败按钮只用于观察错误与重试路径。")
            }
        }
    }
}

private fun stateLabel(state: AsyncState<Profile>): String = when (state) {
    AsyncState.Idle -> "初始"
    AsyncState.Loading -> "加载中"
    is AsyncState.Success -> "成功"
    is AsyncState.Failure -> "失败"
    AsyncState.Cancelled -> "已取消"
}
