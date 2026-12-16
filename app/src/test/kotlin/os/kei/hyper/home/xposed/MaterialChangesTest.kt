package os.kei.hyper.home.xposed

import org.junit.Assert.assertEquals
import org.junit.Test

class MaterialChangesTest {
  private enum class Feature { DOCK, ICON, LABEL }

  @Test fun burstQueuesOnceAndRetryAndAllChannelsSurvive() {
    val changes = MaterialChanges(Feature::class.java)
    val target = mutableSetOf<Feature>()
    var posted = 0
    changes.offer(Feature.LABEL) { false }
    repeat(50) {
      changes.offer(Feature.DOCK) { posted++; true }
      changes.offer(Feature.ICON) { posted++; true }
    }
    changes.drainTo(target)
    assertEquals(1, posted)
    assertEquals(setOf(Feature.DOCK, Feature.ICON), target)
    changes.offer(null) { posted++; true }
    changes.drainTo(target)
    assertEquals(2, posted)
    assertEquals(Feature.entries.toSet(), target)
  }
}
