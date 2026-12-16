package os.kei.hyper.home.status

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SingleIconRefreshTest {
  @Test fun exactPackageAndBoundedUserRequestOnly() {
    fun valid(name: String = "com.example.app", serial: Long = 0, deadline: Long = 2500) =
      SingleIconRefresh.valid(name, serial, deadline, now = 500)
    assertTrue(valid())
    assertTrue(valid(serial = 23, deadline = 501))
    assertFalse(valid(serial = -1))
    assertFalse(valid(deadline = 500))
    assertFalse(valid(deadline = 2501))
    listOf("", "*", "com.example.*", " com.example.app", "com.example.app/Activity",
      "com.example.app,com.example.other", "a." + "a".repeat(222)).forEach { assertFalse(valid(it)) }
  }
}
