package os.kei.hyper.home.xposed

import java.util.EnumSet

/** Preference callbacks may arrive together on different Binder threads. Queue only the first. */
internal class MaterialChanges<T : Enum<T>>(private val type: Class<T>) {
  private val pending = EnumSet.noneOf(type)

  @Synchronized fun offer(channel: T?, enqueue: () -> Boolean) {
    val first = pending.isEmpty()
    if (channel == null) pending.addAll(EnumSet.allOf(type)) else pending.add(channel)
    if (first && !enqueue()) pending.clear()
  }

  @Synchronized fun drainTo(target: MutableSet<T>) {
    target.addAll(pending)
    pending.clear()
  }
}
