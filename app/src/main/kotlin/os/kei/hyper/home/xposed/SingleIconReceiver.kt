package os.kei.hyper.home.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Binder
import android.os.Handler
import android.os.SystemClock
import os.kei.hyper.home.BuildConfig
import os.kei.hyper.home.status.SingleIconRefresh

internal fun registerSingleIconRefresh(
  context: Context,
  handler: Handler,
  registrations: MonitorRegistrations,
  active: () -> Boolean,
  notify: (Context, String, Long, () -> Boolean) -> Int,
  failure: (Throwable) -> Unit,
) {
  val receiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      if (!active() || !isOrderedBroadcast || intent.action != SingleIconRefresh.ACTION) return
      try {
        if (sentFromPackage != BuildConfig.APPLICATION_ID ||
          sentFromUid != context.packageManager.getPackageUid(BuildConfig.APPLICATION_ID, 0)) return
        val name = intent.getStringExtra("name") ?: return
        val serial = intent.getLongExtra("serial", -1)
        val deadline = intent.getLongExtra("deadline", 0)
        if (!SingleIconRefresh.valid(name, serial, deadline, SystemClock.elapsedRealtime())) return
        val token = Binder.clearCallingIdentity()
        try {
          val sent = notify(context, name, serial) { active() && SystemClock.elapsedRealtime() < deadline }
          resultCode = if (sent > 0) SingleIconRefresh.SENT else SingleIconRefresh.UNAVAILABLE
        } finally {
          Binder.restoreCallingIdentity(token)
        }
      } catch (e: Exception) {
        failure(e)
      }
    }
  }
  context.registerReceiver(receiver, IntentFilter(SingleIconRefresh.ACTION), SingleIconRefresh.PERMISSION,
    handler, Context.RECEIVER_EXPORTED)
  registrations.own { context.unregisterReceiver(receiver) }
}
