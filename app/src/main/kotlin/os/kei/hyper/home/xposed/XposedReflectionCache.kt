package os.kei.hyper.home.xposed

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Generation-owned reflection lookup cache.
 *
 * Cache hits are allocation-free: members are indexed by owner [Class] and member name instead of
 * composite keys, and zero-parameter lookups reuse [NO_PARAMS]. Never store an instance in a
 * host-owned [ClassValue] or static process root across API 102 hot reloads.
 */
internal class XposedReflectionCache(
  private val onAmbiguousMethod: ((Class<*>, String, Int, Method, List<Method>) -> Unit)? = null,
) {
  private val fields = ConcurrentHashMap<Class<*>, ConcurrentHashMap<String, Any>>()
  private val declaredFields = ConcurrentHashMap<Class<*>, ConcurrentHashMap<String, Any>>()
  private val publicFields = ConcurrentHashMap<Class<*>, ConcurrentHashMap<String, Any>>()
  private val publicMethods = ConcurrentHashMap<Class<*>, ConcurrentHashMap<String, Array<ExactEntry>>>()
  private val declaredMethods = ConcurrentHashMap<Class<*>, ConcurrentHashMap<String, Array<ExactEntry>>>()
  private val anyMethods = ConcurrentHashMap<Class<*>, ConcurrentHashMap<String, Array<Any?>>>()

  /** Field declared on [owner] or the nearest superclass declaring [name]. */
  @Throws(NoSuchFieldException::class)
  fun field(owner: Class<*>, name: String): Field {
    val byName = fields[owner]
    val cached = byName?.get(name)
    if (cached is Field) return cached
    if (cached === MISSING) throw NoSuchFieldException("${owner.name}.$name")
    val bucket = byName ?: fields.computeIfAbsent(owner) { ConcurrentHashMap() }
    var current: Class<*>? = owner
    while (current != null) {
      try {
        val resolved = current.getDeclaredField(name)
        resolved.isAccessible = true
        val raced = bucket.putIfAbsent(name, resolved)
        return (raced as? Field) ?: resolved
      } catch (_: NoSuchFieldException) {
        current = current.superclass
      }
    }
    bucket.putIfAbsent(name, MISSING)
    throw NoSuchFieldException("${owner.name}.$name")
  }

  /** Field declared directly on [owner], matching [Class.getDeclaredField]. */
  @Throws(NoSuchFieldException::class)
  fun declaredField(owner: Class<*>, name: String): Field {
    val byName = declaredFields[owner]
    val cached = byName?.get(name)
    if (cached is Field) return cached
    if (cached === MISSING) throw NoSuchFieldException("${owner.name}.$name")
    val bucket = byName ?: declaredFields.computeIfAbsent(owner) { ConcurrentHashMap() }
    val resolved = try {
      owner.getDeclaredField(name).apply { isAccessible = true }
    } catch (absent: NoSuchFieldException) {
      bucket.putIfAbsent(name, MISSING)
      throw absent
    }
    val raced = bucket.putIfAbsent(name, resolved)
    return (raced as? Field) ?: resolved
  }

  /** Public field on [owner] or its supertypes, matching [Class.getField]. */
  @Throws(NoSuchFieldException::class)
  fun publicField(owner: Class<*>, name: String): Field {
    val byName = publicFields[owner]
    val cached = byName?.get(name)
    if (cached is Field) return cached
    if (cached === MISSING) throw NoSuchFieldException("${owner.name}.$name")
    val bucket = byName ?: publicFields.computeIfAbsent(owner) { ConcurrentHashMap() }
    val resolved = try {
      owner.getField(name).apply { isAccessible = true }
    } catch (absent: NoSuchFieldException) {
      bucket.putIfAbsent(name, MISSING)
      throw absent
    }
    val raced = bucket.putIfAbsent(name, resolved)
    return (raced as? Field) ?: resolved
  }

  /** Zero-parameter public method lookup without vararg array allocation. */
  @Throws(NoSuchMethodException::class)
  fun publicMethod(owner: Class<*>, name: String): Method =
    exactLookup(publicMethods, owner, name, NO_PARAMS, declaredOnly = false)

  /** Public method matching [Class.getMethod]. */
  @Throws(NoSuchMethodException::class)
  fun publicMethod(owner: Class<*>, name: String, vararg parameterTypes: Class<*>): Method =
    exactLookup(publicMethods, owner, name, parameterTypes, declaredOnly = false)

  /** Zero-parameter declared method lookup without vararg array allocation. */
  @Throws(NoSuchMethodException::class)
  fun declaredMethod(owner: Class<*>, name: String): Method =
    exactLookup(declaredMethods, owner, name, NO_PARAMS, declaredOnly = true)

  /** Declared method matching [Class.getDeclaredMethod]. */
  @Throws(NoSuchMethodException::class)
  fun declaredMethod(owner: Class<*>, name: String, vararg parameterTypes: Class<*>): Method =
    exactLookup(declaredMethods, owner, name, parameterTypes, declaredOnly = true)

  /** First method matching [name] and [argCount], walking declared methods upward then public ones. */
  @Throws(NoSuchMethodException::class)
  fun anyMethod(owner: Class<*>, name: String, argCount: Int): Method {
    require(argCount >= 0) { "Negative argument count: $argCount" }
    val byName = anyMethods[owner]
    val slots = byName?.get(name)
    val cached = if (slots != null && argCount < slots.size) slots[argCount] else null
    if (cached is Method) return cached
    if (cached === MISSING) throw NoSuchMethodException("${owner.name}.$name/$argCount")
    val bucket = byName ?: anyMethods.computeIfAbsent(owner) { ConcurrentHashMap() }
    val resolved = findAnyMethod(owner, name, argCount)?.apply { isAccessible = true }
    val published = publishSlot(bucket, name, argCount, resolved ?: MISSING)
    if (resolved != null && published === resolved && onAmbiguousMethod != null) {
      val candidates = distinctCandidates(owner, name, argCount)
      if (candidates.size > 1) {
        onAmbiguousMethod.invoke(owner, name, argCount, resolved, candidates)
      }
    }
    if (published is Method) return published
    throw NoSuchMethodException("${owner.name}.$name/$argCount")
  }

  private fun exactLookup(
    table: ConcurrentHashMap<Class<*>, ConcurrentHashMap<String, Array<ExactEntry>>>,
    owner: Class<*>,
    name: String,
    parameterTypes: Array<out Class<*>>,
    declaredOnly: Boolean,
  ): Method {
    val byName = table[owner]
    val cached = byName?.let { findExact(it[name], parameterTypes) }
    if (cached != null) {
      return cached.method ?: throw NoSuchMethodException("${owner.name}.$name")
    }
    val bucket = byName ?: table.computeIfAbsent(owner) { ConcurrentHashMap() }
    val resolved = try {
      val method = if (declaredOnly) {
        owner.getDeclaredMethod(name, *parameterTypes)
      } else {
        owner.getMethod(name, *parameterTypes)
      }
      method.isAccessible = true
      method
    } catch (absent: NoSuchMethodException) {
      publishExact(bucket, name, parameterTypes, null)
      throw absent
    }
    val published = publishExact(bucket, name, parameterTypes, resolved)
    return published.method ?: throw NoSuchMethodException("${owner.name}.$name")
  }

  private class ExactEntry(
    val parameterTypes: Array<Class<*>>,
    val method: Method?,
  )

  companion object {
    private val MISSING = Any()
    private val NO_PARAMS = emptyArray<Class<*>>()
    private val NO_SLOTS = emptyArray<Any?>()

    internal fun findAnyMethod(type: Class<*>, name: String, argCount: Int): Method? {
      var current: Class<*>? = type
      while (current != null) {
        for (method in current.declaredMethods) {
          if (method.name == name && method.parameterCount == argCount) return method
        }
        current = current.superclass
      }
      for (method in type.methods) {
        if (method.name == name && method.parameterCount == argCount) return method
      }
      return null
    }

    internal fun distinctCandidates(type: Class<*>, name: String, argCount: Int): List<Method> {
      val candidates = ArrayList<Method>()
      fun addCandidate(method: Method) {
        if (method.name != name || method.parameterCount != argCount || method.isBridge || method.isSynthetic) return
        val params = method.parameterTypes
        if (candidates.none { it.parameterTypes.contentEquals(params) }) {
          candidates += method
        }
      }
      var current: Class<*>? = type
      while (current != null) {
        for (method in current.declaredMethods) addCandidate(method)
        current = current.superclass
      }
      for (method in type.methods) addCandidate(method)
      return candidates
    }

    private fun publishSlot(
      byName: ConcurrentHashMap<String, Array<Any?>>,
      name: String,
      argCount: Int,
      value: Any,
    ): Any {
      var published: Any = value
      byName.compute(name) { _, existing ->
        val current = existing ?: NO_SLOTS
        if (argCount < current.size && current[argCount] != null) {
          published = current[argCount]!!
          current
        } else {
          val updated = current.copyOf(maxOf(current.size, argCount + 1))
          updated[argCount] = value
          published = value
          updated
        }
      }
      return published
    }

    private fun findExact(entries: Array<ExactEntry>?, parameterTypes: Array<out Class<*>>): ExactEntry? {
      if (entries == null) return null
      for (entry in entries) {
        if (entry.parameterTypes.contentEquals(parameterTypes)) return entry
      }
      return null
    }

    private fun publishExact(
      byName: ConcurrentHashMap<String, Array<ExactEntry>>,
      name: String,
      parameterTypes: Array<out Class<*>>,
      method: Method?,
    ): ExactEntry {
      var published: ExactEntry? = null
      byName.compute(name) { _, existing ->
        val found = findExact(existing, parameterTypes)
        if (found != null) {
          published = found
          existing
        } else {
          val copy = if (parameterTypes.isEmpty()) NO_PARAMS else Array(parameterTypes.size) { parameterTypes[it] }
          val entry = ExactEntry(copy, method)
          published = entry
          if (existing == null) arrayOf(entry) else existing + entry
        }
      }
      return published!!
    }
  }
}
