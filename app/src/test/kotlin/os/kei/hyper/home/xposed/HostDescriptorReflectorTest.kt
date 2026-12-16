package os.kei.hyper.home.xposed

import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luckypray.dexkit.util.DexSignUtil
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod

class HostDescriptorReflectorTest {
  private val loader: ClassLoader = requireNotNull(javaClass.classLoader)

  @Test
  fun reflectionNeverInitializesTargetClassClinit() {
    val probeClass = "${javaClass.name}\$ClinitProbe"
    val internalName = probeClass.replace('.', '/')
    assertFalse(clinitExecuted.get())

    val method = HostDescriptorReflector.resolveMethod("L$internalName;->ping(I)Z", loader, accessible = true)
    val field = HostDescriptorReflector.resolveField("L$internalName;->secret:Ljava/lang/String;", loader, accessible = true)

    assertEquals("ping", method.name)
    assertEquals("secret", field.name)
    assertFalse("Class.forName(name, false, loader) must not execute <clinit>", clinitExecuted.get())
  }

  @Test
  fun resolvesPrimitivesVoidAndMultiDimensionalArrays() {
    val owner = "L${TypesFixture::class.java.name.replace('.', '/')};"
    val descriptor = "$owner->kitchenSink(ZBCSIJFD[I[[Ljava/lang/String;)[B"
    val resolved = HostDescriptorReflector.resolveMethod(descriptor, loader, accessible = true)
    assertEquals(descriptor, DexSignUtil.getDescriptor(resolved))
    assertEquals(ByteArray::class.java, resolved.returnType)

    val voidDescriptor = "$owner->noop()V"
    val voidMethod = HostDescriptorReflector.resolveMethod(voidDescriptor, loader)
    assertEquals(Void.TYPE, voidMethod.returnType)
    assertFalse(voidMethod.isAccessible)
  }

  @Test
  fun disambiguatesBridgeAndCovariantOverrideByReturnType() {
    val owner = "L${CovariantChild::class.java.name.replace('.', '/')};"
    val specific = HostDescriptorReflector.resolveMethod(
      "$owner->produce(Ljava/lang/Object;)Ljava/lang/String;",
      loader,
      exactOwner = true,
    )
    val bridge = HostDescriptorReflector.resolveMethod(
      "$owner->produce(Ljava/lang/Object;)Ljava/lang/Object;",
      loader,
      exactOwner = true,
    )

    assertEquals(String::class.java, specific.returnType)
    assertEquals(Any::class.java, bridge.returnType)
    assertTrue("Expected JVM bridge method", bridge.isBridge)
    assertFalse("Expected non-bridge covariant override", specific.isBridge)
  }

  @Test
  fun walksSuperclassForInheritedMembersUnlessExactOwnerIsRequested() {
    val childOwner = "L${InheritedChild::class.java.name.replace('.', '/')};"
    val methodDesc = "$childOwner->inheritedMethod(J)Ljava/lang/String;"
    val fieldDesc = "$childOwner->inheritedField:I"

    val method = HostDescriptorReflector.resolveMethod(methodDesc, loader, accessible = true)
    val field = HostDescriptorReflector.resolveField(fieldDesc, loader, accessible = true)

    assertEquals(InheritedParent::class.java, method.declaringClass)
    assertEquals(InheritedParent::class.java, field.declaringClass)

    assertThrows(NoSuchMethodException::class.java) {
      HostDescriptorReflector.resolveMethod(methodDesc, loader, exactOwner = true)
    }
    assertThrows(NoSuchFieldException::class.java) {
      HostDescriptorReflector.resolveField(fieldDesc, loader, exactOwner = true)
    }
  }

  @Test
  fun rejectsConstructorAndMismatchedFieldType() {
    val owner = "L${TypesFixture::class.java.name.replace('.', '/')};"
    assertThrows(IllegalArgumentException::class.java) {
      HostDescriptorReflector.resolveMethod("$owner-><init>()V", loader)
    }
    assertThrows(NoSuchFieldException::class.java) {
      HostDescriptorReflector.resolveField("$owner->count:Ljava/lang/String;", loader)
    }
    val validField = DexField("$owner->count:I").reflectField(loader, accessible = true)
    assertEquals(Int::class.javaPrimitiveType, validField.type)
    val validMethod = DexMethod("$owner->noop()V").reflectMethod(loader, accessible = true)
    assertEquals("noop", validMethod.name)
  }

  private class ClinitProbe {
    @Suppress("unused")
    private val secret: String = "hidden"

    @Suppress("unused")
    private fun ping(value: Int): Boolean = value > 0

    companion object {
      init {
        clinitExecuted.set(true)
      }
    }
  }

  private class TypesFixture {
    @Suppress("unused")
    private val count: Int = 7

    @Suppress("unused")
    private fun noop() = Unit

    @Suppress("unused")
    private fun kitchenSink(
      z: Boolean,
      b: Byte,
      c: Char,
      s: Short,
      i: Int,
      j: Long,
      f: Float,
      d: Double,
      ints: IntArray,
      grid: Array<Array<String>>,
    ): ByteArray = ByteArray(0)
  }

  private open class CovariantParent<T> {
    open fun produce(input: Any): T = throw UnsupportedOperationException()
  }

  private class CovariantChild : CovariantParent<String>() {
    override fun produce(input: Any): String = input.toString()
  }

  private open class InheritedParent {
    @Suppress("unused")
    private val inheritedField: Int = 42

    @Suppress("unused")
    protected fun inheritedMethod(id: Long): String = id.toString()
  }

  private class InheritedChild : InheritedParent()

  companion object {
    private val clinitExecuted = AtomicBoolean(false)
  }
}
