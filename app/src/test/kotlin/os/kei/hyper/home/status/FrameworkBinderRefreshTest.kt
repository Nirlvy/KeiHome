package os.kei.hyper.home.status

import io.github.libxposed.service.HookedTarget.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameworkBinderRefreshTest {
  private val currentVersion = 123001404L

  private fun snapshot(
    apiVersion: Int = 102,
    systemInScope: Boolean = true,
    state: State? = State.UP_TO_DATE,
    loadedVersionCode: Long = currentVersion,
  ) = FrameworkSnapshot(
    name = "LSPosed",
    apiVersion = apiVersion,
    systemInScope = systemInScope,
    target = state?.let { FrameworkTarget(it, loadedVersionCode) },
    launcherTarget = null,
  )

  @Test fun normalColdStartOutsideUpdateWindowDoesNotRefreshProactively() {
    val policy = StaleServiceBinderPolicy(
      firstInstallTimeMs = 1_000_000L,
      lastUpdateTimeMs = 2_000_000L,
      installedVersionCode = currentVersion,
    )
    assertNull(
      policy.onFrameworkSnapshot(
        generation = 1L,
        boundAtWallMs = 2_000_000L + 60_000L,
        snapshot = snapshot(),
        nowElapsedMs = 10_000L,
      ),
    )
  }

  @Test fun freshInstallDoesNotRefreshProactively() {
    val policy = StaleServiceBinderPolicy(
      firstInstallTimeMs = 2_000_000L,
      lastUpdateTimeMs = 2_000_000L,
      installedVersionCode = currentVersion,
    )
    assertNull(
      policy.onFrameworkSnapshot(
        generation = 1L,
        boundAtWallMs = 2_000_450L,
        snapshot = snapshot(),
        nowElapsedMs = 10_000L,
      ),
    )
  }

  @Test fun bindingInPostUpdateWindowRefreshesOnceSystemIsUpToDate() {
    val policy = StaleServiceBinderPolicy(
      firstInstallTimeMs = 1_000_000L,
      lastUpdateTimeMs = 2_000_000L,
      installedVersionCode = currentVersion,
    )
    // While system_server still runs the old generation, do not waste the refresh early.
    assertNull(
      policy.onFrameworkSnapshot(
        generation = 1L,
        boundAtWallMs = 2_000_450L,
        snapshot = snapshot(state = State.UP_TO_DATE, loadedVersionCode = currentVersion - 1),
        nowElapsedMs = 10_000L,
      ),
    )
    // Once system_server settles on the installed version, refresh immediately.
    assertEquals(
      BinderRefreshReason.POST_UPDATE_SETTLED,
      policy.onFrameworkSnapshot(
        generation = 1L,
        boundAtWallMs = 2_000_450L,
        snapshot = snapshot(state = State.UP_TO_DATE, loadedVersionCode = currentVersion),
        nowElapsedMs = 12_000L,
      ),
    )
    // Concurrent snapshots while refresh is in flight do not re-trigger.
    assertNull(
      policy.onFrameworkSnapshot(
        generation = 1L,
        boundAtWallMs = 2_000_450L,
        snapshot = snapshot(),
        nowElapsedMs = 12_100L,
      ),
    )
    policy.onRefreshFinished(newBindingArrived = true, reason = BinderRefreshReason.POST_UPDATE_SETTLED)
    // New binding generation stays quiet even if still within the 25s wall-clock window.
    assertNull(
      policy.onFrameworkSnapshot(
        generation = 2L,
        boundAtWallMs = 2_002_500L,
        snapshot = snapshot(),
        nowElapsedMs = 13_000L,
      ),
    )
  }

  @Test fun clockIndependentPreUpdateObservationTriggersWhenSystemSettles() {
    val policy = StaleServiceBinderPolicy(
      firstInstallTimeMs = 1_000_000L,
      lastUpdateTimeMs = 2_000_000L,
      installedVersionCode = currentVersion,
    )
    // Even if boundAtWallMs is far outside the wall-clock window (e.g. NTP jump),
    // observing system_server in RELOADING/STALE on this binding proves it predates settlement.
    assertNull(
      policy.onFrameworkSnapshot(
        generation = 1L,
        boundAtWallMs = 9_999_999L,
        snapshot = snapshot(state = State.RELOADING, loadedVersionCode = currentVersion - 1),
        nowElapsedMs = 10_000L,
      ),
    )
    assertEquals(
      BinderRefreshReason.POST_UPDATE_SETTLED,
      policy.onFrameworkSnapshot(
        generation = 1L,
        boundAtWallMs = 9_999_999L,
        snapshot = snapshot(state = State.UP_TO_DATE, loadedVersionCode = currentVersion),
        nowElapsedMs = 12_000L,
      ),
    )
  }

  @Test fun reactiveTimeoutRecoveryIsBoundedPerGenerationCooldownAndResetsOnSuccess() {
    val policy = StaleServiceBinderPolicy(
      firstInstallTimeMs = 1_000_000L,
      lastUpdateTimeMs = 2_000_000L,
      installedVersionCode = currentVersion,
    )
    val normalWallMs = 3_000_000L
    // Timeout when system is not UP_TO_DATE or API < 102 does not trigger.
    assertNull(
      policy.onRuntimeStatusTimeout(
        generation = 1L,
        boundAtWallMs = normalWallMs,
        snapshot = snapshot(apiVersion = 101),
        nowElapsedMs = 10_000L,
      ),
    )
    assertNull(
      policy.onRuntimeStatusTimeout(
        generation = 1L,
        boundAtWallMs = normalWallMs,
        snapshot = snapshot(state = State.STALE, loadedVersionCode = currentVersion - 1),
        nowElapsedMs = 10_000L,
      ),
    )
    // First timeout while system is UP_TO_DATE triggers reactive refresh.
    assertEquals(
      BinderRefreshReason.RUNTIME_STATUS_TIMEOUT,
      policy.onRuntimeStatusTimeout(
        generation = 1L,
        boundAtWallMs = normalWallMs,
        snapshot = snapshot(),
        nowElapsedMs = 10_000L,
      ),
    )
    policy.onRefreshFinished(newBindingArrived = false, reason = BinderRefreshReason.RUNTIME_STATUS_TIMEOUT)
    // Same generation does not spin even after cooldown if framework ignored new PID.
    assertNull(
      policy.onRuntimeStatusTimeout(
        generation = 1L,
        boundAtWallMs = normalWallMs,
        snapshot = snapshot(),
        nowElapsedMs = 50_000L,
      ),
    )
    // If a new binding generation arrives later, cooldown still guards immediate retry.
    assertNull(
      policy.onRuntimeStatusTimeout(
        generation = 2L,
        boundAtWallMs = normalWallMs + 5_000L,
        snapshot = snapshot(),
        nowElapsedMs = 15_000L,
      ),
    )
    // Second reactive attempt allowed after cooldown on new generation.
    assertEquals(
      BinderRefreshReason.RUNTIME_STATUS_TIMEOUT,
      policy.onRuntimeStatusTimeout(
        generation = 2L,
        boundAtWallMs = normalWallMs + 5_000L,
        snapshot = snapshot(),
        nowElapsedMs = 30_000L,
      ),
    )
    policy.onRefreshFinished(newBindingArrived = true, reason = BinderRefreshReason.RUNTIME_STATUS_TIMEOUT)
    // Max attempts (2) reached: third attempt blocked even on generation 3 after cooldown.
    assertNull(
      policy.onRuntimeStatusTimeout(
        generation = 3L,
        boundAtWallMs = normalWallMs + 40_000L,
        snapshot = snapshot(),
        nowElapsedMs = 60_000L,
      ),
    )
    // A successful runtime status query resets the reactive budget.
    policy.onRuntimeStatusSuccess()
    assertEquals(
      BinderRefreshReason.RUNTIME_STATUS_TIMEOUT,
      policy.onRuntimeStatusTimeout(
        generation = 3L,
        boundAtWallMs = normalWallMs + 40_000L,
        snapshot = snapshot(),
        nowElapsedMs = 60_000L,
      ),
    )
  }

  @Test fun frameworkConnectionAssignsMonotonicGenerationsAndRestoresPreviousOnDeath() {
    val ctor = io.github.libxposed.service.XposedService::class.java
      .declaredConstructors.single { it.parameterCount == 1 }
      .apply { isAccessible = true }
    val iface = ctor.parameterTypes[0]
    val proxy = java.lang.reflect.Proxy.newProxyInstance(
      iface.classLoader,
      arrayOf(iface),
    ) { _, _, _ -> null }
    val first = ctor.newInstance(proxy) as io.github.libxposed.service.XposedService
    val second = ctor.newInstance(proxy) as io.github.libxposed.service.XposedService
    FrameworkConnection.onServiceBind(first)
    try {
      val firstRecord = FrameworkConnection.bindingOf(first)
      org.junit.Assert.assertNotNull(firstRecord)
      org.junit.Assert.assertSame(first, FrameworkConnection.binding.value?.service)
      FrameworkConnection.onServiceBind(second)
      try {
        val secondRecord = FrameworkConnection.bindingOf(second)
        org.junit.Assert.assertNotNull(secondRecord)
        org.junit.Assert.assertTrue(secondRecord!!.generation > firstRecord!!.generation)
        org.junit.Assert.assertSame(second, FrameworkConnection.binding.value?.service)
      } finally {
        FrameworkConnection.onServiceDied(second)
      }
      org.junit.Assert.assertSame(first, FrameworkConnection.binding.value?.service)
      assertNull(FrameworkConnection.bindingOf(second))
    } finally {
      FrameworkConnection.onServiceDied(first)
    }
  }
}
