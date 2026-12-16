package os.kei.hyper.home.xposed

/**
 * Decides when to request a Home-only icon theme reload after an archive replacement.
 *
 * Ordinary `light <-> dark` swaps keep the exact same MAML selector set: the batched package
 * refresh redraws mounted workspace/dock/folder icons cleanly, while Home's drawer keeps its
 * grid items alive with the images they were built with. Those ordinary swaps therefore wait
 * until the screen has been off for [delayMs], cancelling if the screen wakes before then.
 *
 * Structural `primary <-> light/dark` swaps add or remove hundreds of flattened `fancy_icons/`
 * MAML selectors. Home's running engine keeps its earlier `MamlIconWidget` classification and
 * can render removed selectors blank until the UI reloads. Structural swaps therefore
 * request a reload immediately regardless of lock-screen or wake state (including behind Keyguard right
 * after boot), and are never dropped by a subsequent ordinary switch or screen transition.
 *
 * Not thread-safe; the owner calls it from one worker.
 */
internal class LauncherRebuildSchedule(val delayMs: Long = DELAY_MS) {
  /** The archive changed after Home last started. */
  var pending = false
    private set

  /** A structural `primary <-> static` replacement requires an immediate Home rebuild. */
  var structuralPending = false
    private set

  /** Returns the delay to wait, or null to wait for the next screen-off. */
  fun archiveReplaced(interactive: Boolean, structural: Boolean = false): Long? {
    pending = true
    if (structural) {
      structuralPending = true
      return 0L
    }
    // Never downgrade an already-pending structural rebuild to a deferred screen-off wait.
    if (structuralPending) return 0L
    return if (interactive) null else delayMs
  }

  /** Returns the delay to wait, or null when Home needs no rebuild. */
  fun screenOff(): Long? {
    if (!pending) return null
    return if (structuralPending) 0L else delayMs
  }

  /** PowerManager may report a transition before the broadcast reaches this worker. */
  fun due(interactive: Boolean): Boolean {
    if (!pending) return false
    if (!structuralPending && interactive) return false
    pending = false
    structuralPending = false
    return true
  }

  /** The rebuild did not happen; retry at the next screen-off without spinning. */
  fun retry() {
    structuralPending = false
    pending = true
  }

  /** The user is back; ordinary drawer rebuilds wait for screen-off while structural rebuilds stay due. */
  fun screenOn(): Long? {
    if (!pending) return null
    return if (structuralPending) 0L else null
  }

  companion object {
    const val DELAY_MS = 3_000L
  }
}
