package os.kei.hyper.home.xposed

import java.lang.ref.PhantomReference
import java.lang.ref.WeakReference
import org.junit.Assert.*
import org.junit.Test

class RetiredDexQueueTest {
  private val loader = object : ClassLoader(null) {}
  private val active = object : ClassLoader(null) {}
  private var epoch: Long? = 5
  private var closed = 0
  private var succeed = true
  private val access = object : RetiredDexQueue.Access {
    override fun ownedBy(loader: ClassLoader): Array<Any> = arrayOf(Any())
    override fun supports(file: Any) = file.javaClass === Any::class.java
    override fun completedCollections() = epoch
    override fun close(file: Any): Boolean { closed++; return succeed }
  }
  private fun queue() = RetiredDexQueue(access) {}
  private fun first(wire: Array<*>) = (wire[2] as Array<*>).first() as Array<*>

  @Test fun bothWitnessesAndALaterCollectionAreRequiredAcrossOwnerChanges() {
    val wire = queue().exportWith(loader)
    val owner = queue().apply { restore(wire, active) }
    val record = first(wire)
    (record[0] as WeakReference<*>).clear()
    owner.drain()
    epoch = 6
    owner.drain()
    assertEquals(0, closed)
    (record[1] as PhantomReference<*>).clear()
    owner.drain()
    assertEquals(0, closed)
    val next = queue().apply { restore(owner.exportWith(active), object : ClassLoader(null) {}) }
    next.drain()
    assertEquals(0, closed)
    epoch = 7
    next.drain()
    assertEquals(1, closed)
    assertEquals(1, next.pending)
    next.drain()
    assertEquals(1, closed)
  }

  @Test fun missingOrResetCounterAndFailedCloseDoNotReleaseEarly() {
    val wire = queue().exportWith(loader)
    val owner = queue().apply { restore(wire, active) }
    val record = first(wire)
    (record[0] as WeakReference<*>).clear()
    (record[1] as PhantomReference<*>).clear()
    for (value in listOf(null, -1L, 100L, 5L, 5L)) {
      epoch = value
      owner.drain()
      assertEquals(0, closed)
    }
    succeed = false
    epoch = 6
    repeat(2) { owner.drain() }
    assertEquals(1, closed)
    assertEquals(1, owner.pending)
    epoch = 7
    succeed = true
    owner.drain()
    assertEquals(0, owner.pending)
    assertEquals(2, closed)
  }

  @Test fun rejectsWrongOwnerAndDuplicateRecordsAndCarriesCooldown() {
    val initial = queue()
    assertTrue(initial.allowHint(10L))
    val wire = initial.exportWith(loader)
    assertThrows(IllegalArgumentException::class.java) { queue().restore(wire, loader) }
    val restored = queue().apply { restore(wire, active) }
    assertFalse(restored.allowHint(59_000_000_000L))
    assertTrue(restored.allowHint(60_000_000_010L))
    wire[2] = arrayOf(first(wire), first(wire))
    assertThrows(IllegalArgumentException::class.java) { queue().restore(wire, active) }
  }

  @Test fun rejectsAStrongOrUnwitnessedRecordEvenWithAnOldCounter() {
    val wire = queue().exportWith(loader)
    val record = first(wire)
    wire[2] = arrayOf(arrayOf(record[0], record[1], record[2], 0L))
    assertThrows(IllegalArgumentException::class.java) { queue().restore(wire, active) }
    wire[2] = arrayOf(arrayOf(record[0], record[1], arrayOf("not a dex"), null))
    assertThrows(IllegalArgumentException::class.java) { queue().restore(wire, active) }
    assertEquals(0, closed)
  }

  @Test fun failedPublicationAndRetryExportOneNeutralRecord() {
    val state = ModuleReloadState(loader, "test", { "ok" }, {}, dexAccess = access)
    var wire: Any? = null
    assertThrows(IllegalStateException::class.java) {
      state.retire({ wire = it; error("reject") }) { send -> send(null); true }
    }
    val old = first((wire as Array<*>)[3] as Array<*>)
    assertTrue(state.retire({ wire = it }) { send -> send(null); true })
    val next = first((wire as Array<*>)[3] as Array<*>)
    assertSame(old[0], next[0])
    assertSame(old[1], next[1])
    assertTrue(state.retire({ assertSame(wire, it) }) { error("must not publish twice") })
    assertEquals(0, closed)
  }

  @Test fun fullDexQueueDefersBeforeStoppingEvenIfLoaderHistoryWasPruned() {
    val owners = List(RetiredDexQueue.MAX_PENDING + 1) { object : ClassLoader(null) {} }
    var wire: Any? = null
    owners.dropLast(1).forEach { owner ->
      val state = ModuleReloadState(owner, "test", { "ok" }, {}, dexAccess = access)
      state.restore(wire)
      assertTrue(state.retire({ wire = it }) { send -> send(null); true })
      val history = RetiredGenerationLedger.restoreRequired((wire as Array<*>)[2])
      history.pendingReferences().forEach { it.clear() }
    }
    val state = ModuleReloadState(owners.last(), "test", { "ok" }, {}, dexAccess = access)
    state.restore(wire)
    assertEquals(0, state.snapshot().pending)
    assertFalse(state.retire({ error("no export") }) { error("leave runtime installed") })
    assertEquals(0, closed)
  }
}
