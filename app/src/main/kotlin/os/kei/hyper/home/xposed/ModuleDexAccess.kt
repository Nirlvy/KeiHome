@file:Suppress("DEPRECATION")

package os.kei.hyper.home.xposed

import android.os.Debug
import dalvik.system.BaseDexClassLoader
import dalvik.system.DexFile

/** Only the API 102 module's in-memory DEX objects qualify. Never write ART cookies. */
internal object ModuleDexAccess : RetiredDexQueue.Access {
  private class Fields {
    val paths = BaseDexClassLoader::class.java.getDeclaredField("pathList").apply { isAccessible = true }
    val elements = paths.type.getDeclaredField("dexElements").apply { isAccessible = true }
    val dex = elements.type.componentType!!.getDeclaredField("dexFile").apply { isAccessible = true }
    val cookie = DexFile::class.java.getDeclaredField("mInternalCookie").apply { isAccessible = true }
  }
  private val fields by lazy { Fields() }

  override fun ownedBy(loader: ClassLoader): Array<Any> {
    require(loader === ModuleDexAccess::class.java.classLoader && loader is BaseDexClassLoader)
    val own = fields.elements.get(fields.paths.get(loader)) as Array<*>
    val files = own.mapNotNull { fields.dex.get(it) as? DexFile }.distinct()
    require(files.isNotEmpty() && files.all { it.name == null && supports(it) })
    return files.toTypedArray()
  }

  override fun supports(file: Any): Boolean = file.javaClass === DexFile::class.java

  override fun completedCollections(): Long? = try {
    Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull()
  } catch (_: RuntimeException) {
    null
  }

  override fun close(file: Any): Boolean {
    require(supports(file))
    file as DexFile
    require(file.name == null)
    if (fields.cookie.get(file) != null) file.close()
    return fields.cookie.get(file) == null
  }
}
