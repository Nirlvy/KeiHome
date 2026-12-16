package os.kei.hyper.home.xposed

import java.lang.ref.Reference
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import os.kei.hyper.home.status.RetirementSnapshot.Maintenance
import org.junit.Test

class ModuleRetirementRecoveryTest {
  private fun loader() = object : ClassLoader(null) {}

  private class History(val live: List<ClassLoader>) {
    var wire: Any? = null
    init {
      for (loader in live) {
        val owner = ModuleReloadState(loader, "old", { "ok" }, {})
        owner.restore(wire)
        check(owner.retire({ wire = it }) { publish -> publish(null); true })
      }
    }

    fun refs(): List<WeakReference<*>> =
      RetiredGenerationLedger.restoreRequired((wire as Array<*>)[2]).pendingReferences()
  }

  @Test fun fullLedgerRetriesOffCallbackWithoutStoppingOwnerOrLosingHistory() {
    val history = History(List(16) { loader() })
    val refs = history.refs()
    val ready = CountDownLatch(1)
    val collections = AtomicInteger()
    val caller = Thread.currentThread()
    val reports = java.util.concurrent.CopyOnWriteArrayList<String>()
    val state = ModuleReloadState(loader(), "new", { "ok" }, reports::add, collectRetired = {
      check(Thread.currentThread() !== caller)
      if (collections.incrementAndGet() == 2) {
        refs.first().clear()
        ready.countDown()
      }
    })
    try {
      state.restore(history.wire)
      state.startMaintenance()
      repeat(8) {
        assertFalse(state.retire({ error("full") }) { error("owner must stay active") })
      }
      assertTrue(ready.await(6, TimeUnit.SECONDS))
      assertTrue(state.awaitMaintenance(2_000))
      assertEquals(2, collections.get())
      assertEquals(Maintenance.REQUESTED, state.snapshot().maintenance)
      assertEquals(1L, state.snapshot().cleared)
      assertEquals(15, state.snapshot().pending)
      assertTrue(state.retire({ history.wire = it }) { publish -> publish(null); true })
      assertEquals(16, history.refs().size)
      assertTrue(reports.any { "pending=15 weakCleared=1" in it })
    } finally {
      Reference.reachabilityFence(history)
    }
  }

  @Test fun repeatedFullRequestsAreThrottledAndFailedCollectionCanRecover() {
    val history = History(List(16) { loader() })
    val refs = history.refs()
    val calls = AtomicInteger()
    val failed = CountDownLatch(1)
    val recovered = CountDownLatch(1)
    var now = 0L
    val state = ModuleReloadState(loader(), "new", { "ok" }, {}, collectRetired = {
      if (calls.incrementAndGet() == 1) {
        failed.countDown()
        throw SecurityException()
      }
      refs.take(6).forEach { it.clear() }
      recovered.countDown()
    }, nanoTime = { now })
    fun request() = state.retire({ error("full") }) { error("must not retire") }
    try {
      state.restore(history.wire)
      assertFalse(request())
      assertTrue(failed.await(3, TimeUnit.SECONDS))
      assertTrue(state.awaitMaintenance(2_000))
      assertEquals(Maintenance.UNAVAILABLE, state.snapshot().maintenance)
      now = 59_999_999_999L
      assertFalse(request())
      now++
      assertFalse(request())
      assertTrue(recovered.await(3, TimeUnit.SECONDS))
      assertTrue(state.awaitMaintenance(2_000))
      assertEquals(2, calls.get())
      assertTrue(state.retire({}) { publish -> publish(null); true })
    } finally {
      Reference.reachabilityFence(history)
    }
  }

  @Test fun lateNaturalCollectionSkipsSecondHint() {
    val history = History(List(12) { loader() })
    val refs = history.refs()
    val requested = CountDownLatch(1)
    val calls = AtomicInteger()
    val state = ModuleReloadState(loader(), "new", { "ok" }, {}, collectRetired = {
      calls.incrementAndGet()
      refs.first().clear()
      requested.countDown()
    })
    try {
      state.restore(history.wire)
      state.startMaintenance()
      assertTrue(requested.await(3, TimeUnit.SECONDS))
      assertTrue(state.awaitMaintenance(2_000))
      assertEquals(1, calls.get())
    } finally {
      Reference.reachabilityFence(history)
    }
  }
}
