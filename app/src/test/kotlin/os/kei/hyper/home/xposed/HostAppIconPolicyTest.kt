package os.kei.hyper.home.xposed

import android.content.Context
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostAppIconPolicyTest {
  @Suppress("UNUSED_PARAMETER")
  private object CurrentMaml {
    @JvmStatic fun getIconDrawable(c: Context, i: PackageItemInfo, p: PackageManager): Drawable? = null
    @JvmStatic fun getIconDrawable(c: Context, i: PackageItemInfo, p: PackageManager, t: Long): Drawable? = null
    @JvmStatic fun getIconDrawable(c: Context, i: ResolveInfo, p: PackageManager, t: Long): Drawable? = null
  }

  @Suppress("UNUSED_PARAMETER")
  private object LegacyMaml {
    @JvmStatic fun getIconDrawable(c: Context, i: PackageItemInfo, p: PackageManager): Drawable? = null
  }

  @Suppress("UNUSED_PARAMETER")
  private object OtherMaml {
    @JvmStatic fun getIconDrawable(c: Context, i: PackageItemInfo, p: PackageManager, t: Int): Drawable? = null
    @JvmStatic fun getIconDrawable(c: Context, i: PackageItemInfo, p: PackageManager, t: Long,
      u: android.os.UserHandle): Drawable? = null
  }

  @Test fun mamlUsesOneSharedItemEntryAndKeepsLegacyFallback() {
    for ((type, count) in listOf(CurrentMaml::class.java to 4, LegacyMaml::class.java to 3)) {
      val entry = requireNotNull(HostPublicIconArguments.mamlEntry(type))
      assertEquals(count, entry.parameterCount)
      assertEquals(PackageItemInfo::class.java, entry.parameterTypes[1])
      val args = requireNotNull(HostPublicIconArguments.resolve(entry))
      assertEquals(1, args.itemPosition)
      assertNull(args.applicationPosition)
    }
    assertNull(HostPublicIconArguments.mamlEntry(OtherMaml::class.java))
  }

  @Test fun ownerPackageUriPreservesExactIdentity() {
    assertEquals("com.miui.voiceassistProxy", sidebarIconPackage("pkg_icon://com.miui.voiceassistProxy"))
    assertEquals("os.kei.hyper.home", sidebarIconPackage("pkg_icon://os.kei.hyper.home"))
  }

  @Test fun cloneAndManagedSchemesStayNative() {
    for (uri in listOf("pkg_icon_xspace://com.android.settings",
      "pkg_icon_managed_profile://com.android.settings", "pkg_icon://10@com.android.settings",
      "pkg_icon://com.android.settings/10", "pkg_icon://com.android.settings?user=10"))
      assertNull(uri, sidebarIconPackage(uri))
  }

  @Test fun nonPackageAssetsAreNotEligible() {
    for (uri in listOf(null, "", "file:///sdcard/photo.png", "https://a.b/icon.png",
      "pkg_icon://.android.settings", "pkg_icon://com..settings", "pkg_icon://../etc/passwd",
      "pkg_icon://com.android.settings#icon", "pkg_icon://com.android.settings%2F1"))
      assertNull(uri, sidebarIconPackage(uri))
  }

  @Test fun genericRuntimeIsRestrictedToApprovedHostProcesses() {
    assertTrue(HostAppIconRuntime.supports("com.miui.securitycenter"))
    assertTrue(HostAppIconRuntime.supports("com.miui.securitycenter:ui"))
    assertTrue(HostAppIconRuntime.supports("com.android.settings"))
    assertFalse(HostAppIconRuntime.supports("com.miui.securitycenter:remote"))
    assertFalse(HostAppIconRuntime.supports("com.android.systemui"))
    assertFalse(HostAppIconRuntime.supports("org.example.gallery"))
  }
}
