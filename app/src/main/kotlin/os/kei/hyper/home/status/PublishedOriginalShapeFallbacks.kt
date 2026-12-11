package os.kei.hyper.home.status

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import os.kei.hyper.home.iconpack.ForeignLauncherClasses
import os.kei.hyper.home.iconpack.IconPackComponent
import os.kei.hyper.home.iconpack.NativeAdaptiveIconMask
import os.kei.hyper.home.iconpack.NativeDayNightIcon
import os.kei.hyper.home.iconpack.OriginalAppIcons
import os.kei.hyper.home.iconpack.nativeFallbackProtectedNames
import os.kei.hyper.home.iconpack.nativeLauncherActivityName
import os.kei.hyper.home.iconpack.nativeLauncherIconNames
import os.kei.hyper.home.iconpack.validNativeIconName
import os.kei.hyper.home.iconpack.monet.MonetCandidatePlanner

/** Last-resort APK artwork; only explicit destination masks opt in. Never replace covered art. */
internal object PublishedOriginalShapeFallbacks {
  fun publish(context: Context, overlay: HandoffArchiveOverlay, targets: List<IconPackComponent>,
    preserved: Set<String>, protectedPackages: Set<String>, mask: NativeAdaptiveIconMask,
    sourceDark: (Boolean) -> Boolean, check: () -> Unit) {
    val protected = nativeFallbackProtectedNames(overlay.paths().asSequence()).toMutableSet()
    val pm = context.packageManager
    val groups = targets.distinct().groupBy { it.packageName }
    for ((pkg, allTargets) in groups) {
      check()
      if (pkg in protectedPackages || MonetCandidatePlanner.isLiveDynamicPackage(pkg)) continue
      val keepOriginal = pkg in preserved
      val app = try {
        pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
      } catch (_: PackageManager.NameNotFoundException) { continue }
      catch (_: SecurityException) { continue }
      // Ordinary fallback must not preempt vendor/native system resources.
      if (!keepOriginal && app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) continue
      val activities = allTargets.filter { it.className != null }.ifEmpty { allTargets }
      for (target in activities) {
        check()
        val exact = nativeLauncherActivityName(target)
        // A foreign bare class belongs to its upstream namespace, not this APK.
        val names = listOfNotNull(exact, pkg.takeIf { activities.size == 1 || exact == null })
          .distinct().filter(::validNativeIconName)
        if (names.isEmpty() || names.any { it in protected } || pkg in protected) continue
        // Do not displace an existing legacy alias of an ordinary (non-preserved) target.
        if (!keepOriginal && nativeLauncherIconNames(target).any { it in protected }) continue
        fun render(dark: Boolean): ByteArray? {
          val image = OriginalAppIcons.render(context, target, 192,
            sourceDark(dark), mask = mask, check = check) ?: return null
          return try {
            ByteArrayOutputStream().use { bytes ->
              check(image.compress(Bitmap.CompressFormat.PNG, 100, bytes))
              bytes.toByteArray()
            }
          } finally { image.recycle() }
        }
        val day = render(false) ?: continue
        val night = if (sourceDark(false) == sourceDark(true)) day else render(true) ?: day
        val entries = names.flatMap { name ->
          NativeDayNightIcon.artworkEntries(name, day, night,
            requiresNativeDescriptor = ForeignLauncherClasses.needsArchiveShield(target, protected)).entries
        }.associate { it.key to it.value }
        overlay.putSpooled(entries, check)
        protected.addAll(names)
      }
    }
  }
}
