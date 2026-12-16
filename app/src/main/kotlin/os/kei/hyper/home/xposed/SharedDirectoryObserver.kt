package os.kei.hyper.home.xposed

import android.os.FileObserver
import android.util.Log
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

internal interface ManagedDirectoryWatch {
  fun start()
  fun stop()
}

/**
 * Process-wide multiplexer for Android [FileObserver] directory watches within one module
 * generation.
 *
 * Android's `FileObserver.ObserverThread` indexes observers in a single process-global
 * `HashMap<Integer, WeakReference>` keyed by Linux inotify `wfd`. Calling `startWatching()` on a
 * second `FileObserver` for the same directory (such as `IconPackImportMonitor` and
 * `RecentTaskAppIconRuntime` both watching `/data/system/theme` inside `system_server`) returns
 * the same `wfd`, overwrites the kernel mask, and silently evicts the earlier observer. Sharing
 * one [FileObserver] per canonical directory avoids self-clobbering and keeps teardown clean on
 * API 102 hot reload.
 */
internal class SharedDirectoryObserver(
  private val createWatch: (File, Int, (Int, String?) -> Unit) -> ManagedDirectoryWatch = ::platformWatch,
  private val onSubscriberError: (Exception) -> Unit = { failure ->
    Log.w(TAG, "Shared directory observer subscriber failed", failure)
  },
) {
  private class Subscription(val mask: Int, val onEvent: (Int, String?) -> Unit)

  private class Entry(
    val watch: ManagedDirectoryWatch,
    val mask: Int,
    val subscribers: CopyOnWriteArrayList<Subscription>,
  )

  private val lock = Any()
  private val entries = HashMap<File, Entry>()

  fun watch(directory: File, mask: Int, onEvent: (Int, String?) -> Unit): () -> Unit {
    val key = try { directory.canonicalFile } catch (_: Exception) { directory.absoluteFile }
    val subscription = Subscription(mask, onEvent)
    synchronized(lock) {
      val existing = entries[key]
      if (existing != null && (existing.mask and mask) == mask) {
        existing.subscribers.add(subscription)
      } else {
        val subscribers = existing?.subscribers ?: CopyOnWriteArrayList()
        val unionMask = DEFAULT_WATCH_MASK or (existing?.mask ?: 0) or mask
        subscribers.add(subscription)
        val dispatch: (Int, String?) -> Unit = { event, path ->
          for (subscriber in subscribers) {
            if (event and subscriber.mask != 0) {
              try {
                subscriber.onEvent(event, path)
              } catch (failure: Exception) {
                if (failure is InterruptedException) Thread.currentThread().interrupt()
                else onSubscriberError(failure)
              }
            }
          }
        }
        // Stop the old watch before starting the wider-mask replacement: on Android FileObserver,
        // stopWatching() invokes inotify_rm_watch on the shared wfd and would kill a newer watch.
        existing?.watch?.stop()
        val replacement = createWatch(key, unionMask, dispatch)
        try {
          replacement.start()
        } catch (failure: Throwable) {
          subscribers.remove(subscription)
          if (existing != null && subscribers.isNotEmpty()) {
            val restored = createWatch(key, existing.mask, dispatch)
            runCatching { restored.start() }.onSuccess {
              entries[key] = Entry(restored, existing.mask, subscribers)
            }.onFailure {
              entries.remove(key)
            }
          } else {
            entries.remove(key)
          }
          throw failure
        }
        entries[key] = Entry(replacement, unionMask, subscribers)
      }
    }
    val released = AtomicBoolean(false)
    return {
      if (released.compareAndSet(false, true)) {
        synchronized(lock) {
          val entry = entries[key]
          if (entry != null) {
            entry.subscribers.remove(subscription)
            if (entry.subscribers.isEmpty()) {
              entries.remove(key)
              entry.watch.stop()
            }
          }
        }
      }
    }
  }

  internal fun activeDirectoryCount(): Int = synchronized(lock) { entries.size }

  companion object {
    private const val TAG = "KeiHomeDirWatch"
    /** Pre-arms the full archive event union so later subscribers never bounce the kernel watch. */
    const val DEFAULT_WATCH_MASK: Int =
      FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.MOVED_FROM or FileObserver.DELETE

    val process = SharedDirectoryObserver()

    private fun platformWatch(
      directory: File,
      mask: Int,
      onEvent: (Int, String?) -> Unit,
    ): ManagedDirectoryWatch {
      val observer = object : FileObserver(directory, mask) {
        override fun onEvent(event: Int, path: String?) {
          onEvent(event, path)
        }
      }
      return object : ManagedDirectoryWatch {
        override fun start() = observer.startWatching()
        override fun stop() = observer.stopWatching()
      }
    }
  }
}
