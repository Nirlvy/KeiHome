package os.kei.hyper.home.xposed

import android.os.FileObserver
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedDirectoryObserverTest {
  private class FakeWatch(
    val directory: File,
    val mask: Int,
    val dispatch: (Int, String?) -> Unit,
  ) : ManagedDirectoryWatch {
    var started = 0
    var stopped = 0
    override fun start() { started++ }
    override fun stop() { stopped++ }
  }

  @Test fun multipleSubscribersOnSameDirectoryShareOneWatchAndFilterByMask() {
    val dir = Files.createTempDirectory("keihome-shared-dir-").toFile()
    try {
      val watches = mutableListOf<FakeWatch>()
      val observer = SharedDirectoryObserver(
        createWatch = { file, mask, dispatch ->
          FakeWatch(file, mask, dispatch).also(watches::add)
        },
        onSubscriberError = {},
      )

      val importEvents = mutableListOf<String>()
      val surfaceEvents = mutableListOf<String>()
      val stopImport = observer.watch(dir, FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO) { event, path ->
        importEvents += "$event:$path"
      }
      val stopSurface = observer.watch(
        dir,
        FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.MOVED_FROM or FileObserver.DELETE,
      ) { event, path ->
        surfaceEvents += "$event:$path"
      }

      // Only one underlying watch is created, avoiding Android FileObserver wfd clobbering.
      assertEquals(1, watches.size)
      assertEquals(1, watches.single().started)
      assertEquals(0, watches.single().stopped)
      assertEquals(1, observer.activeDirectoryCount())

      watches.single().dispatch(FileObserver.CLOSE_WRITE, "icons")
      watches.single().dispatch(FileObserver.DELETE, "icons")

      assertEquals(listOf("${FileObserver.CLOSE_WRITE}:icons"), importEvents)
      assertEquals(
        listOf("${FileObserver.CLOSE_WRITE}:icons", "${FileObserver.DELETE}:icons"),
        surfaceEvents,
      )

      // Unsubscribing one keeps the watch alive for the remaining subscriber; repeat calls are no-ops.
      stopSurface()
      stopSurface()
      assertEquals(0, watches.single().stopped)
      watches.single().dispatch(FileObserver.MOVED_TO, "icons")
      assertEquals(
        listOf("${FileObserver.CLOSE_WRITE}:icons", "${FileObserver.MOVED_TO}:icons"),
        importEvents,
      )

      // Unsubscribing the last subscriber stops and removes the watch.
      stopImport()
      assertEquals(1, watches.single().stopped)
      assertEquals(0, observer.activeDirectoryCount())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun subscriberFailureDoesNotBlockOtherSubscribers() {
    val dir = Files.createTempDirectory("keihome-shared-dir-err-").toFile()
    try {
      val watches = mutableListOf<FakeWatch>()
      val errors = mutableListOf<Exception>()
      val observer = SharedDirectoryObserver(
        createWatch = { file, mask, dispatch ->
          FakeWatch(file, mask, dispatch).also(watches::add)
        },
        onSubscriberError = { errors += it },
      )

      var secondDelivered = false
      val stopFirst = observer.watch(dir, FileObserver.CLOSE_WRITE) { _, _ ->
        throw IllegalStateException("boom")
      }
      val stopSecond = observer.watch(dir, FileObserver.CLOSE_WRITE) { _, path ->
        secondDelivered = path == "icons"
      }

      watches.single().dispatch(FileObserver.CLOSE_WRITE, "icons")
      assertTrue(secondDelivered)
      assertEquals(1, errors.size)

      stopFirst()
      stopSecond()
      assertEquals(0, observer.activeDirectoryCount())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun distinctDirectoriesKeepIndependentWatches() {
    val root = Files.createTempDirectory("keihome-shared-dir-multi-").toFile()
    try {
      val dirA = File(root, "a").apply { mkdirs() }
      val dirB = File(root, "b").apply { mkdirs() }
      val watches = mutableListOf<FakeWatch>()
      val observer = SharedDirectoryObserver(
        createWatch = { file, mask, dispatch ->
          FakeWatch(file, mask, dispatch).also(watches::add)
        },
        onSubscriberError = {},
      )

      val stopA = observer.watch(dirA, FileObserver.CLOSE_WRITE) { _, _ -> }
      val stopB = observer.watch(dirB, FileObserver.CLOSE_WRITE) { _, _ -> }
      assertEquals(2, watches.size)
      assertEquals(2, observer.activeDirectoryCount())

      stopA()
      assertEquals(1, watches[0].stopped)
      assertEquals(0, watches[1].stopped)
      assertFalse(observer.activeDirectoryCount() == 0)

      stopB()
      assertEquals(1, watches[1].stopped)
      assertEquals(0, observer.activeDirectoryCount())
    } finally {
      root.deleteRecursively()
    }
  }
}
