package os.kei.hyper.home.xposed

import java.lang.ref.PhantomReference
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.IdentityHashMap

/**
 * A cleared loader and a released DEX mapping are separate observations. Keep only platform
 * objects across handoffs. The previous owner is quiescent before we take a snapshot.
 */
internal class RetiredDexQueue(
  private val access: Access,
  private val report: (String) -> Unit,
) {
  interface Access {
    fun ownedBy(loader: ClassLoader): Array<Any>
    fun supports(file: Any): Boolean
    fun completedCollections(): Long?
    fun close(file: Any): Boolean
  }

  private class Entry(
    val weak: WeakReference<*>,
    val phantom: PhantomReference<*>,
    val files: List<Any>,
    var observed: Long? = null,
  ) {
    fun encode(): Array<Any?> = arrayOf(weak, phantom, files.toTypedArray(), observed)
  }

  // Modified only by the maintenance worker or with exclusive handoff admission.
  private val entries = ArrayList<Entry>()
  private var candidate: Entry? = null
  private var lastHintNanos: Long? = null
  @Volatile var pending = 0
    private set

  fun allowHint(now: Long): Boolean {
    val elapsed = lastHintNanos?.let { now - it }
    if (elapsed != null && elapsed in 0 until HINT_INTERVAL_NANOS) return false
    lastHintNanos = now
    return true
  }

  /** Capture only this module's elements. No traversal of parent or shared loaders. */
  fun exportWith(loader: ClassLoader, trackCurrent: Boolean = true): Array<Any?> {
    check(pending < MAX_PENDING)
    val next = if (!trackCurrent) null else candidate ?: run {
      val files = try {
        access.ownedBy(loader).toList()
      } catch (e: Exception) {
        report("DEX capture unavailable (${e.javaClass.simpleName})")
        emptyList()
      }
      if (files.isEmpty()) null else {
        require(files.size <= MAX_FILES && files.all(access::supports))
        require(files.none { file -> entries.any { entry -> entry.files.any { it === file } } })
        Entry(WeakReference(loader), PhantomReference(loader, ReferenceQueue()), files).also { candidate = it }
      }
    }
    val records = entries.mapTo(ArrayList()) { it.encode() }
    if (next != null) records.add(next.encode())
    return arrayOf(MARKER, lastHintNanos, records.toTypedArray())
  }

  fun restore(raw: Any?, active: ClassLoader) {
    require(raw is Array<*> && raw.size == 3 && raw[0] == MARKER)
    require(raw[1] == null || raw[1] is Long)
    val records = raw[2]
    require(records is Array<*> && records.size <= MAX_PENDING)
    val seen = IdentityHashMap<Any, Boolean>()
    val restored = records.map { record ->
      require(record is Array<*> && record.size == 4)
      val weak = record[0]
      val phantom = record[1]
      val files = record[2]
      val epoch = record[3]
      require(weak is WeakReference<*> && weak.javaClass === WeakReference::class.java)
      require(phantom is PhantomReference<*> && phantom.javaClass === PhantomReference::class.java)
      require(seen.put(weak, true) == null && seen.put(phantom, true) == null)
      @Suppress("UNCHECKED_CAST")
      require(!(weak as WeakReference<Any>).refersTo(active))
      require(files is Array<*> && files.size in 1..MAX_FILES)
      val owned = files.map { file ->
        require(file != null && access.supports(file) && seen.put(file, true) == null)
        file
      }
      require(epoch == null || epoch is Long && epoch >= 0L && weak.refersTo(null) && phantom.refersTo(null))
      Entry(weak, phantom, owned, epoch)
    }
    check(entries.isEmpty())
    entries.addAll(restored)
    lastHintNanos = raw[1] as Long?
    pending = entries.size
  }

  // Summarize witnesses without resurrecting a retired loader via get().
  fun describe(): String {
    val live = entries.count { !it.weak.refersTo(null) }
    val witnessed = entries.count { it.phantom.refersTo(null) }
    val armed = entries.count { it.observed != null }
    return "dexPending=$pending live=$live phantom=$witnessed fenced=$armed"
  }

  /**
   * On ART the phantom witness can precede completion of ClassLinker cleanup. Require a
   * strictly later completed GC. Neither a timeout nor a successful hint permits a close.
   */
  fun drain() {
    var closed = 0
    var retry = 0
    val iterator = entries.iterator()
    while (iterator.hasNext()) {
      val entry = iterator.next()
      if (!entry.weak.refersTo(null) || !entry.phantom.refersTo(null)) continue
      val count = access.completedCollections()?.takeIf { it >= 0L } ?: continue
      val epoch = entry.observed
      if (epoch == null || count < epoch) {
        entry.observed = count
        continue
      }
      if (count == epoch) continue
      val released = try {
        entry.files.all(access::close)
      } catch (failure: Exception) {
        report("DEX close deferred (${failure.javaClass.simpleName})")
        false
      }
      if (released) {
        iterator.remove()
        closed++
      } else {
        retry++
        entry.observed = count
      }
    }
    pending = entries.size
    if (closed != 0 || retry != 0) report("DEX closed=$closed retry=$retry ${describe()}")
  }

  companion object {
    private const val MARKER = "KeiHome.OwnedDex.v1"
    private const val MAX_FILES = 16
    private const val HINT_INTERVAL_NANOS = 60_000_000_000L
    const val MAX_PENDING = 16
  }
}
