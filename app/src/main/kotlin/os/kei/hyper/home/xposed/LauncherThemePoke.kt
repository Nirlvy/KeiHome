package os.kei.hyper.home.xposed

import android.content.res.Configuration
import java.util.concurrent.ConcurrentHashMap

/**
 * Tells only HyperOS Home that its icon theme changed, so it reopens `/data/system/theme/icons`.
 *
 * Home's Dart `ThemeChangeSignals.handleConfigEvent` calls `ThemeResourcesSystem.poke` only for a
 * theme configuration event. Only that path rechecks the icons package; ordinary lookups and
 * night-mode handling keep the already open archive. A *global* theme change cannot be used:
 * ActivityTaskManager relaunches every activity that does not handle CONFIG_THEME (0x400000),
 * observed for the Launcher and the foreground app whatever the MIUI flags. A process-level
 * ConfigurationChangeItem is not turned into an activity relaunch by the server.
 *
 * Ordinary pokes use a flag outside MiuiConfiguration's restart set. For cache rebuilds,
 * send the icon change to Home itself so it can manage its UI and gesture service together.
 * Home's process sequence then runs ahead of the global one; [poke] always increments past
 * both, and the caller repeats it after a real icon-theme change ([ahead]) so Home still sees that.
 */
internal object LauncherThemePoke {
  const val LAUNCHER = "com.miui.home"
  /** MiuiConfiguration.THEME_FLAG_FREE_HOME_DEPRECATED: no component restarts for it. */
  private const val NO_RESTART_FLAG = 2_097_152L

  /** JVM-wide, so a hot-reloaded module generation continues from the same sequence. */
  private const val DELIVERED_KEY = "keihome.launcher.theme.sequence.v1"

  /**
   * Highest sequence delivered to Home. Global dispatches reset the server's last-reported copy
   * to the global value, while Home keeps the higher one, so the server copy cannot be trusted.
   * A reload must not restart from zero: Home would ignore a sequence it has already passed.
   */
  private var delivered: Int
    get() = System.getProperty(DELIVERED_KEY)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    set(value) { System.setProperty(DELIVERED_KEY, value.toString()) }

  /** A poke reached Home in this system_server, so Home's sequence may be ahead of the global one. */
  val ahead: Boolean get() = delivered > 0

  // Descriptors live with this module generation. Never retain a service, process or lock.
  private val service by lazy { Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java) }
  private val extraField by lazy { Configuration::class.java.getField("extraConfig") }
  // ClassValue stores the value on the host Class. A module-defined descriptor there
  // roots its loader for the life of system_server. Only the generation owns these maps.
  private val controllers = ConcurrentHashMap<Class<*>, Controller>()
  private class Controller(type: Class<*>) {
    private val base = ancestor(type, "com.android.server.wm.WindowProcessController")
    val configuration = type.getMethod("getConfiguration")
    val last = base.getDeclaredField("mLastReportedConfiguration").apply { isAccessible = true }
    val dispatch = base.getDeclaredMethod("dispatchConfiguration", Configuration::class.java).apply { isAccessible = true }
    val state by lazy { base.getDeclaredMethod("getReportedProcState").apply { isAccessible = true } }
  }
  private val managers = ConcurrentHashMap<Class<*>, Manager>()
  private class Manager(type: Class<*>) {
    private val base = ancestor(type, "com.android.server.wm.ActivityTaskManagerService")
    val lock = base.getDeclaredField("mGlobalLock").apply { isAccessible = true }
    val lookup = base.getDeclaredMethod("getProcessController", String::class.java, Int::class.javaPrimitiveType)
      .apply { isAccessible = true }
  }
  private val extraConfigs = ConcurrentHashMap<Class<*>, ExtraConfig>()
  private class ExtraConfig(type: Class<*>) {
    val sequence = type.getField("themeChanged")
    val flags = type.getField("themeChangedFlags")
  }

  fun poke(launcherUid: Int): String = dispatch(launcherUid, NO_RESTART_FLAG)

  /**
   * Home also hosts TouchInteractionService. Killing its process to clear drawer or MAML caches
   * can break gesture navigation. Request the launcher's own icon reload, scoped to this user.
   * A missing controller means the next Home starts with the current archive.
   */
  fun requestIconReload(
    launcherUid: Int,
    userId: Int,
    stillDue: () -> Boolean,
    sendToHome: (Int, Long, () -> Boolean) -> String = ::dispatch,
  ): String {
    if (launcherUid < 0) return "no-launcher-uid"
    if (userId < 0) return "no-current-user"
    val uid = userId * PER_USER_RANGE + launcherUid % PER_USER_RANGE
    return sendToHome(uid, SystemServerProfile.THEME_FLAG_ICON, stillDue)
  }

  /** Takes the WM global lock. A caller may hold the UiModeManager lock (UiMode -> WM), no WM lock. */
  private fun dispatch(launcherUid: Int, themeFlags: Long, stillDue: () -> Boolean = { true }): String {
    if (launcherUid < 0) return "no-launcher-uid"
    val atms = service
      .invoke(null, "activity_task") ?: return "no-atms"
    val manager = managers[atms.javaClass] ?: managers.computeIfAbsent(atms.javaClass, ::Manager)
    // Service lookup can overlap wake-up. Check power state before acquiring the WM lock.
    if (!stillDue()) return "deferred-screen-transition"
    synchronized(manager.lock.get(atms)!!) {
      val process = manager.lookup.invoke(atms, LAUNCHER, launcherUid) ?: return "no-process"
      val controller = controllers[process.javaClass] ?: controllers.computeIfAbsent(process.javaClass, ::Controller)
      val config = Configuration(controller.configuration.invoke(process) as Configuration)
      val reported = controller.last.get(process) as Configuration
      val extra = extraField.get(config) ?: return "no-miui-config"
      val extraConfig = extraConfigs[extra.javaClass] ?: extraConfigs.computeIfAbsent(extra.javaClass, ::ExtraConfig)
      val sequence = extraConfig.sequence
      val flags = extraConfig.flags
      val last = synchronized(reported) { extraField.get(reported)?.let(sequence::getInt) } ?: 0
      val next = maxOf(sequence.getInt(extra), last, delivered) + 1
      sequence.setInt(extra, next)
      flags.setLong(extra, themeFlags)
      controller.dispatch.invoke(process, config)
      delivered = next
      val state = runCatching {
        controller.state.invoke(process)
      }.getOrNull()
      return "sent theme=$next flags=$themeFlags uid=$launcherUid procState=$state"
    }
  }

  private const val PER_USER_RANGE = 100_000

  private fun ancestor(type: Class<*>, name: String): Class<*> =
    generateSequence(type) { it.superclass }.firstOrNull { it.name == name }
      ?: error("Expected $name, found ${type.name}")
}
