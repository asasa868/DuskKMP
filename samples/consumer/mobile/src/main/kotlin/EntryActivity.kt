/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 调用对应候选库，保留可执行的压缩入口。
 */
package consumer.mobile

/** 启动并记录候选库入口结果，供压缩制品运行门禁核验。 */
class EntryActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val result = consumer.entry()
        android.util.Log.i("DuskConsumer", result)
        setContentView(android.widget.TextView(this).apply { text = result })
    }
}
