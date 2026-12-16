package os.kei.hyper.home.status

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import os.kei.hyper.home.BuildConfig
import os.kei.hyper.home.data.PreservedIcons

/** The receipt counts Home callbacks, never successful paints or theme publications. */
internal object SingleIconRefresh {
  const val ACTION = BuildConfig.APPLICATION_ID + ".REFRESH_ONE_ICON"
  const val PERMISSION = BuildConfig.APPLICATION_ID + ".permission.REFRESH_ONE_ICON"
  const val SENT = 1
  const val UNAVAILABLE = 2
  private const val TTL = 2000L

  fun valid(name: String, serial: Long, deadline: Long, now: Long) =
    serial >= 0 && deadline > now && deadline - now <= TTL && PreservedIcons.isValidPackageName(name)

  suspend fun request(context: Context, name: String, serial: Long): Int =
    withTimeoutOrNull(TTL) {
      suspendCancellableCoroutine { continuation ->
        val result = object : BroadcastReceiver() {
          override fun onReceive(context: Context, intent: Intent) {
            if (continuation.isActive) continuation.resume(resultCode)
          }
        }
        val intent = Intent(ACTION).setPackage("android")
          .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
          .putExtra("name", name).putExtra("serial", serial)
          .putExtra("deadline", SystemClock.elapsedRealtime() + TTL)
        try {
          context.sendOrderedBroadcast(intent, null, BroadcastOptions.makeBasic()
            .setShareIdentityEnabled(true).toBundle(), result, Handler(Looper.getMainLooper()), 0, null, null)
        } catch (_: RuntimeException) {
          if (continuation.isActive) continuation.resume(UNAVAILABLE)
        }
      }
    } ?: 0
}
