package os.kei.hyper.home.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherRebuildScheduleTest {
  @Test fun aSwitchWhileTheScreenIsOffRebuildsAfterTheDelay() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertEquals(100L, schedule.archiveReplaced(interactive = false))
    assertTrue(schedule.due(interactive = false))
  }

  @Test fun interactiveSwitchWaitsThroughAnInterruptedSleepAndRebuildsOnce() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertNull(schedule.archiveReplaced(interactive = true))
    assertFalse(schedule.due(interactive = true))
    assertEquals(100L, schedule.screenOff())
    // PowerManager can wake before the screen-on broadcast reaches the worker.
    assertFalse(schedule.due(interactive = true))
    assertTrue(schedule.pending)
    assertEquals(100L, schedule.screenOff())
    assertTrue(schedule.due(interactive = false))
    assertFalse(schedule.due(interactive = false))
    assertNull(schedule.screenOff())
  }

  @Test fun noChangeMeansNoRebuild() {
    val schedule = LauncherRebuildSchedule()
    assertNull(schedule.screenOff())
    assertNull(schedule.screenOn())
    assertFalse(schedule.due(interactive = false))
  }

  @Test fun aFailedRebuildIsRetriedAtTheNextScreenOff() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    schedule.archiveReplaced(interactive = false)
    assertTrue(schedule.due(interactive = false))
    schedule.retry()
    assertEquals(100L, schedule.screenOff())
  }

  @Test fun structuralPrimaryToStaticSwapRebuildsImmediatelyWhenUnlockedOrOnLockScreen() {
    // Post-apply and post-reboot primary -> static swaps remove flattened MAML selectors;
    // Home must rebuild immediately even when interactive or behind keyguard so icons never blank.
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertEquals(0L, schedule.archiveReplaced(interactive = true, structural = true))
    assertTrue(schedule.structuralPending)
    assertTrue(schedule.due(interactive = true))
    assertFalse(schedule.pending)
    assertFalse(schedule.structuralPending)
  }

  @Test fun structuralSwapWhileAsleepRebuildsImmediatelyAndSurvivesScreenWake() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertEquals(0L, schedule.archiveReplaced(interactive = false, structural = true))
    assertEquals(0L, schedule.screenOn())
    assertTrue(schedule.due(interactive = true))
    assertFalse(schedule.pending)
  }

  @Test fun structuralSwapSurvivesScreenOffBeforeRunning() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertEquals(0L, schedule.archiveReplaced(interactive = true, structural = true))
    assertEquals(0L, schedule.screenOff())
    assertTrue(schedule.due(interactive = false))
    assertFalse(schedule.pending)
  }

  @Test fun ordinarySwitchCannotDowngradePendingStructuralRebuild() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertEquals(0L, schedule.archiveReplaced(interactive = true, structural = true))
    assertEquals(0L, schedule.archiveReplaced(interactive = true, structural = false))
    assertTrue(schedule.structuralPending)
    assertTrue(schedule.due(interactive = true))
  }

  @Test fun failedStructuralRebuildFallsBackToNextScreenOffWithoutSpinning() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertEquals(0L, schedule.archiveReplaced(interactive = true, structural = true))
    assertTrue(schedule.due(interactive = true))
    schedule.retry()
    assertTrue(schedule.pending)
    assertFalse(schedule.structuralPending)
    assertFalse(schedule.due(interactive = true))
    assertNull(schedule.screenOn())
    assertEquals(100L, schedule.screenOff())
    assertTrue(schedule.due(interactive = false))
  }

  @Test fun ordinarySwitchCanceledByScreenOnWaitsForNextScreenOff() {
    val schedule = LauncherRebuildSchedule(delayMs = 100)
    assertEquals(100L, schedule.archiveReplaced(interactive = false, structural = false))
    assertNull(schedule.screenOn())
    assertFalse(schedule.due(interactive = true))
    assertTrue(schedule.pending)
    assertEquals(100L, schedule.screenOff())
    assertTrue(schedule.due(interactive = false))
  }
}
