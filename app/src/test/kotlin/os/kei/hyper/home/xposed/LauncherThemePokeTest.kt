package os.kei.hyper.home.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherThemePokeTest {
  @Test fun structuralSwapRequestsOnlyTheCurrentUsersHomeIconChange() {
    val schedule = LauncherRebuildSchedule()
    schedule.archiveReplaced(interactive = true, structural = true)
    val deliveries = mutableListOf<Pair<Int, Long>>()
    val status = LauncherThemePoke.requestIconReload(10123, 10, { schedule.due(interactive = true) }) {
        uid, flags, stillDue ->
      assertTrue(stillDue())
      deliveries += uid to flags
      "sent"
    }
    assertEquals("sent", status)
    assertEquals(listOf(1010123 to 8L), deliveries)
    assertFalse(schedule.pending)
  }

  @Test fun drawerReloadChecksWakeStateAtDispatch() {
    val schedule = LauncherRebuildSchedule()
    schedule.archiveReplaced(interactive = false)
    var awake = false
    LauncherThemePoke.requestIconReload(10123, 0, { schedule.due(awake) }) { _, _, stillDue ->
      awake = true
      assertFalse(stillDue())
      "deferred-screen-transition"
    }
    assertTrue(schedule.pending)
    assertTrue(schedule.due(interactive = false))
  }

  @Test fun unavailableHomeIdentityNeverDispatchesToAnotherUser() {
    for ((uid, user) in listOf(-1 to 0, 10123 to -1)) {
      val result = LauncherThemePoke.requestIconReload(uid, user, { error("consumed") }) { _, _, _ ->
        error("unexpected theme change")
      }
      assertTrue(result.startsWith("no-"))
    }
  }
}
