package os.kei.hyper.home.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class XposedReflectionCacheTest {
  @Suppress("unused")
  private open class Base {
    private var baseValue = 7
    @JvmField var publicBase = 11

    open fun overrideMe(): Int = 1
    fun baseOnly(value: String): Int = value.length
    private fun baseSecret(): Int = 42
  }

  @Suppress("unused")
  private class Child : Base() {
    private var childValue = 3
    @JvmField var publicChild = 19

    override fun overrideMe(): Int = 2
    private fun single(value: Int): Int = value * 2
  }

  @Suppress("unused")
  private class Overloaded {
    private fun pick(value: Int): Int = value
    private fun pick(value: String): Int = value.length
  }

  @Test fun fieldResolvesThroughSuperclassAndCachesHitsAndMisses() {
    val cache = XposedReflectionCache()
    val field = cache.field(Child::class.java, "baseValue")
    assertEquals(Base::class.java, field.declaringClass)
    assertEquals(7, field.getInt(Child()))
    assertSame(field, cache.field(Child::class.java, "baseValue"))
    assertSame(cache.field(Child::class.java, "childValue"), cache.field(Child::class.java, "childValue"))
    assertThrows(NoSuchFieldException::class.java) { cache.field(Child::class.java, "absent") }
    assertThrows(NoSuchFieldException::class.java) { cache.field(Child::class.java, "absent") }
  }

  @Test fun declaredFieldMissDoesNotPoisonInheritedFieldOrPublicField() {
    val cache = XposedReflectionCache()
    assertThrows(NoSuchFieldException::class.java) { cache.declaredField(Child::class.java, "baseValue") }
    assertThrows(NoSuchFieldException::class.java) { cache.declaredField(Child::class.java, "baseValue") }
    assertEquals(Base::class.java, cache.field(Child::class.java, "baseValue").declaringClass)
    assertThrows(NoSuchFieldException::class.java) { cache.declaredField(Child::class.java, "baseValue") }

    val publicBase = cache.publicField(Child::class.java, "publicBase")
    assertSame(publicBase, cache.publicField(Child::class.java, "publicBase"))
    assertEquals(11, publicBase.getInt(Child()))
    assertThrows(NoSuchFieldException::class.java) { cache.publicField(Child::class.java, "childValue") }
  }

  @Test fun publicAndDeclaredMethodsKeepExactLookupBoundaries() {
    val cache = XposedReflectionCache()
    val zeroArg = cache.publicMethod(Child::class.java, "overrideMe")
    assertSame(zeroArg, cache.publicMethod(Child::class.java, "overrideMe"))
    assertEquals(2, zeroArg.invoke(Child()))

    val baseOnly = cache.publicMethod(Child::class.java, "baseOnly", String::class.java)
    assertSame(baseOnly, cache.publicMethod(Child::class.java, "baseOnly", String::class.java))
    assertThrows(NoSuchMethodException::class.java) {
      cache.publicMethod(Child::class.java, "baseOnly", Int::class.javaObjectType)
    }
    assertThrows(NoSuchMethodException::class.java) {
      cache.publicMethod(Child::class.java, "single", Int::class.javaPrimitiveType!!)
    }

    val declared = cache.declaredMethod(Child::class.java, "single", Int::class.javaPrimitiveType!!)
    assertSame(declared, cache.declaredMethod(Child::class.java, "single", Int::class.javaPrimitiveType!!))
    assertEquals(10, declared.invoke(Child(), 5))
    assertThrows(NoSuchMethodException::class.java) {
      cache.declaredMethod(Child::class.java, "baseSecret")
    }
    assertEquals(42, cache.declaredMethod(Base::class.java, "baseSecret").invoke(Base()))
  }

  @Test fun anyMethodCachesAritySlotsIndependentlyAndReportsAmbiguityOnce() {
    val events = mutableListOf<String>()
    val cache = XposedReflectionCache { owner, name, argCount, _, candidates ->
      events += "${owner.simpleName}.$name/$argCount:${candidates.size}"
    }
    val single = cache.anyMethod(Child::class.java, "single", 1)
    assertSame(single, cache.anyMethod(Child::class.java, "single", 1))
    assertThrows(NoSuchMethodException::class.java) { cache.anyMethod(Child::class.java, "single", 0) }
    assertThrows(NoSuchMethodException::class.java) { cache.anyMethod(Child::class.java, "single", 3) }
    assertSame(single, cache.anyMethod(Child::class.java, "single", 1))
    assertEquals(Child::class.java, cache.anyMethod(Child::class.java, "overrideMe", 0).declaringClass)
    assertTrue(events.isEmpty())

    val first = cache.anyMethod(Overloaded::class.java, "pick", 1)
    val second = cache.anyMethod(Overloaded::class.java, "pick", 1)
    assertSame(first, second)
    assertEquals(listOf("Overloaded.pick/1:2"), events)
    assertNull(XposedReflectionCache.findAnyMethod(Child::class.java, "missing", 0))
  }
}
