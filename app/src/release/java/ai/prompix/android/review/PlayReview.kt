package ai.prompix.android.review

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.google.android.play.core.review.ReviewInfo
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

internal object PlayReview {
    private val counterLock = Mutex()
    // This gate is shared across activities so simultaneous eligible copies launch at most one card.
    private val presentationLock = Mutex()

    suspend fun afterDetailCopy(activity: ComponentActivity) {
        val context = activity.applicationContext
        val prefs = context.getSharedPreferences("play-review", Context.MODE_PRIVATE)
        val version = withContext(Dispatchers.IO) {
            val version = installedPlayVersion(context) ?: return@withContext null
            counterLock.withLock {
                val count = ReviewPolicy.countCopy(prefs.getInt("copies", 0))
                prefs.edit().putInt("copies", count).apply()
                version.takeIf {
                    ReviewPolicy.eligible(count, it, prefs.getString("version", null),
                        prefs.getLong("attempt", 0), System.currentTimeMillis())
                }
            }
        } ?: return

        if (!presentationLock.tryLock()) return
        try {
            delay(1500)
            if (!activity.canPresent() || prefs.getString("version", null) == version) return
            val manager = ReviewManagerFactory.create(context)
            val info = manager.requestInfo() ?: return
            if (!activity.canPresent()) return
            manager.launchReviewFlow(activity, info)
            prefs.edit().putString("version", version).putLong("attempt", System.currentTimeMillis()).apply()
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            // Play or the presenting activity can become unavailable. The copy has already succeeded.
        } finally {
            presentationLock.unlock()
        }
    }

    private fun ComponentActivity.canPresent() =
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && !isDestroyed && hasWindowFocus()

    @Suppress("DEPRECATION")
    private fun installedPlayVersion(context: Context): String? {
        val pm = context.packageManager
        val name = context.packageName
        val flags = context.applicationInfo.flags
        return try {
            val installer = if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(name).installingPackageName
                else pm.getInstallerPackageName(name)
            val developmentBuild = flags and (ApplicationInfo.FLAG_DEBUGGABLE or ApplicationInfo.FLAG_TEST_ONLY) != 0
            if (!ReviewPolicy.acceptsInstall(name, developmentBuild, installer)) return null
            pm.getPackageInfo(name, 0).versionName
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private suspend fun ReviewManager.requestInfo(): ReviewInfo? = suspendCancellableCoroutine { continuation ->
        requestReviewFlow().addOnCompleteListener { task ->
            if (continuation.isActive) continuation.resume(if (task.isSuccessful) task.result else null)
        }
    }
}
