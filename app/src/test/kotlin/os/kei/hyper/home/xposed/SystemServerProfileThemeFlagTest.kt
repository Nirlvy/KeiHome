package os.kei.hyper.home.xposed

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemServerProfileThemeFlagTest {
  private interface FakeExtraConfigInterface

  private open class FakeBaseMiuiConfig(
    @JvmField var themeChangedFlags: Long,
  ) : FakeExtraConfigInterface

  private class FakeDerivedMiuiConfig(flags: Long) : FakeBaseMiuiConfig(flags)

  @Test fun interfaceDeclaredExtraConfigResolvesRuntimeFieldAndChecksIconBit() {
    // Mirrors HyperOS 4: Configuration.extraConfig has declared type IMiuiConfiguration (interface),
    // while the runtime instance is MiuiConfiguration holding themeChangedFlags.
    val preResolvedFromInterface = SystemServerProfile.resolveThemeChangedFlagsField(
      FakeExtraConfigInterface::class.java,
      FakeExtraConfigInterface::class.java.classLoader,
    )
    assertNull(preResolvedFromInterface)

    assertTrue(SystemServerProfile.hasIconThemeChangedFlag(FakeBaseMiuiConfig(8L), preResolvedFromInterface))
    assertTrue(SystemServerProfile.hasIconThemeChangedFlag(FakeDerivedMiuiConfig(0x18L), preResolvedFromInterface))
    assertFalse(SystemServerProfile.hasIconThemeChangedFlag(FakeBaseMiuiConfig(0x10L), preResolvedFromInterface))
    assertFalse(SystemServerProfile.hasIconThemeChangedFlag(FakeBaseMiuiConfig(2_097_152L), preResolvedFromInterface))
    assertFalse(SystemServerProfile.hasIconThemeChangedFlag(FakeBaseMiuiConfig(0L), preResolvedFromInterface))
    assertFalse(SystemServerProfile.hasIconThemeChangedFlag(null, preResolvedFromInterface))
  }

  @Test fun concretePreResolvedFieldWorksAcrossHierarchy() {
    val field = SystemServerProfile.findFieldInHierarchy(FakeDerivedMiuiConfig::class.java, "themeChangedFlags")
    assertNotNull(field)
    assertTrue(SystemServerProfile.hasIconThemeChangedFlag(FakeDerivedMiuiConfig(8L), field))
    assertFalse(SystemServerProfile.hasIconThemeChangedFlag(FakeDerivedMiuiConfig(4L), field))
  }
}
