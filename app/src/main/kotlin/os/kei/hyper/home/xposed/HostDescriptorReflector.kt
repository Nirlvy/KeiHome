package os.kei.hyper.home.xposed

import java.lang.reflect.Field
import java.lang.reflect.Method
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.util.DexSignUtil
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod

/**
 * Pure-Java DEX descriptor reflection helper for hooked processes.
 *
 * Uses `DexMethod` / `DexField` strictly as descriptor parsers and loads types with
 * `Class.forName(name, false, loader)`. This avoids DexKit's `InstanceUtil` pitfalls:
 * - Never executes target `<clinit>` static initializers on background workers.
 * - Never falls back to `NativeReflect` JNI.
 * - Never retains target `ClassLoader` references inside DexKit's `AdaptiveLoaderCache` across
 *   API 102 hot reloads.
 * - Disambiguates JVM covariant / bridge method overloads by matching exact return type alongside
 *   name and parameter types.
 */
internal object HostDescriptorReflector {
  fun loadType(typeName: String, loader: ClassLoader): Class<*> = when (typeName) {
    "boolean" -> java.lang.Boolean.TYPE
    "byte" -> java.lang.Byte.TYPE
    "char" -> java.lang.Character.TYPE
    "short" -> java.lang.Short.TYPE
    "int" -> java.lang.Integer.TYPE
    "long" -> java.lang.Long.TYPE
    "float" -> java.lang.Float.TYPE
    "double" -> java.lang.Double.TYPE
    "void" -> Void.TYPE
    else -> Class.forName(
      if (typeName.endsWith("[]")) DexSignUtil.getTypeSign(typeName).replace('/', '.') else typeName,
      false,
      loader,
    )
  }

  fun resolveMethod(
    descriptor: String,
    loader: ClassLoader,
    accessible: Boolean = false,
    exactOwner: Boolean = false,
  ): Method {
    val signature = DexMethod(descriptor)
    require(signature.isMethod) { "Expected method descriptor, got: $descriptor" }
    val owner = loadType(signature.className, loader)
    val params = signature.paramTypeNames.map { loadType(it, loader) }.toTypedArray()
    val expectedReturn = loadType(signature.returnTypeName, loader)
    var cursor: Class<*>? = owner
    while (cursor != null) {
      val exact = cursor.declaredMethods.firstOrNull { method ->
        method.name == signature.name &&
          method.returnType == expectedReturn &&
          method.parameterTypes.contentEquals(params)
      }
      if (exact != null) {
        if (accessible) exact.isAccessible = true
        return exact
      }
      if (exactOwner) break
      cursor = cursor.superclass
    }
    throw NoSuchMethodException(descriptor)
  }

  fun resolveField(
    descriptor: String,
    loader: ClassLoader,
    accessible: Boolean = false,
    exactOwner: Boolean = false,
  ): Field {
    val signature = DexField(descriptor)
    val owner = loadType(signature.className, loader)
    val expectedType = loadType(signature.typeName, loader)
    var cursor: Class<*>? = owner
    while (cursor != null) {
      val exact = cursor.declaredFields.firstOrNull { field ->
        field.name == signature.name && field.type == expectedType
      }
      if (exact != null) {
        if (accessible) exact.isAccessible = true
        return exact
      }
      if (exactOwner) break
      cursor = cursor.superclass
    }
    throw NoSuchFieldException(descriptor)
  }
}

internal fun MethodData.reflectMethod(
  loader: ClassLoader,
  accessible: Boolean = false,
  exactOwner: Boolean = false,
): Method = HostDescriptorReflector.resolveMethod(descriptor, loader, accessible, exactOwner)

internal fun FieldData.reflectField(
  loader: ClassLoader,
  accessible: Boolean = false,
  exactOwner: Boolean = false,
): Field = HostDescriptorReflector.resolveField(descriptor, loader, accessible, exactOwner)

internal fun DexMethod.reflectMethod(
  loader: ClassLoader,
  accessible: Boolean = false,
  exactOwner: Boolean = false,
): Method = HostDescriptorReflector.resolveMethod(toString(), loader, accessible, exactOwner)

internal fun DexField.reflectField(
  loader: ClassLoader,
  accessible: Boolean = false,
  exactOwner: Boolean = false,
): Field = HostDescriptorReflector.resolveField(toString(), loader, accessible, exactOwner)
