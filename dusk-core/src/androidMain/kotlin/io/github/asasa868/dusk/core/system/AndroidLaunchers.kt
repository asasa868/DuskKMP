package io.github.asasa868.dusk.core.system

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 在活动启动前构造，取消等待后仍消费原面板的回调，避免串单。 */
internal class PendingResult<T>(activity: ComponentActivity) : DefaultLifecycleObserver {
    private var pending: CompletableDeferred<T>? = null
    init { activity.lifecycle.addObserver(this) }
    fun deliver(result: T) { pending?.complete(result); pending = null }
    override fun onDestroy(owner: LifecycleOwner) { pending?.cancel(); pending = null }
    suspend fun await(launch: () -> Unit): T {
        pending?.join()
        val result = CompletableDeferred<T>()
        pending = result
        try { launch() } catch (error: Throwable) { pending = null; throw error }
        return result.await()
    }
}

/** 在活动创建时注册，运行时请求按系统版本和目标版本分级。 */
public class AndroidPermissionRequester(private val activity: ComponentActivity) : PermissionRequester() {
    private val result = PendingResult<Boolean>(activity)
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission(), result::deliver)
    override suspend fun request(key: Permission): PermissionStatus {
        val sdk = Build.VERSION.SDK_INT
        val permission = when (key) {
            Permission.CAMERA -> "android.permission.CAMERA"
            Permission.MICROPHONE -> "android.permission.RECORD_AUDIO"
            Permission.NOTIFICATIONS -> if (sdk >= 33) "android.permission.POST_NOTIFICATIONS" else {
                val manager = activity.getSystemService(android.app.NotificationManager::class.java)
                return if (manager?.areNotificationsEnabled() == true) PermissionStatus.GRANTED else PermissionStatus.DENIED
            }
            Permission.LOCAL_NETWORK -> when {
                sdk >= 37 && activity.applicationInfo.targetSdkVersion >= 37 -> "android.permission.ACCESS_LOCAL_NETWORK"
                sdk >= 36 -> return PermissionStatus.UNKNOWN
                else -> "android.permission.INTERNET"
            }
            else -> return PermissionStatus.UNSUPPORTED
        }
        if (activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return PermissionStatus.GRANTED
        val declared = activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        if (declared == null || permission !in declared) return PermissionStatus.DENIED
        if (result.await { launcher.launch(permission) }) return PermissionStatus.GRANTED
        return if (activity.shouldShowRequestPermissionRationale(permission)) PermissionStatus.DENIED else PermissionStatus.PERMANENTLY_DENIED
    }
    override fun openSettings(): Outcome<Unit> = try {
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.packageName)))
        Outcome.Value(Unit)
    } catch (_: android.content.ActivityNotFoundException) { super.openSettings() }
}

/** 页面标识必须在宿主白名单中，返回值通过约定的字符串字段解码。 */
public class AndroidPageLauncher(
    private val activity: ComponentActivity, private val events: AndroidAppEvents, targets: Map<String, Class<out Activity>>,
) : PageLauncher() {
    private val destinations = targets.toMap()
    private val lock = Mutex()
    private val result = PendingResult<Outcome<String>>(activity)
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val data = it.data?.getStringExtra("dusk.result")
        result.deliver(if (it.resultCode == Activity.RESULT_OK && data != null) Outcome.Value(data)
            else Outcome.Failure(DuskFailure("页面未返回结果", "page_cancelled")))
    }
    private fun intent(id: String, payload: String): Intent? = destinations[id]?.let {
        Intent(activity, it).putExtra("dusk.input", payload)
    }
    override suspend fun launch(id: String, payload: String): Outcome<String> = lock.withLock {
        val target = intent(id, payload) ?: return@withLock Outcome.Unsupported(id, "page_missing")
        result.await { launcher.launch(target) }
    }
    override fun replace(id: String, payload: String): Boolean {
        val target = intent(id, payload) ?: return false
        activity.startActivity(target)
        events.finish(true)
        return true
    }
    override fun back(): Boolean = events.finish(false)
}
