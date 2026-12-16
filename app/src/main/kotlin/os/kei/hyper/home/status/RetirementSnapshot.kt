package os.kei.hyper.home.status

/** Weak-loader observations for the system process, never a claim about released memory. */
internal data class RetirementSnapshot(
  val pending: Int,
  val cleared: Long,
  val maintenance: Maintenance,
) {
  enum class Maintenance { NONE, RUNNING, CHECKED, REQUESTED, UNAVAILABLE }

  fun encode(): String = "$pending|$cleared|${maintenance.name}"

  companion object {
    const val EXTRA = "os.kei.hyper.home.retirement.v1"

    fun decode(raw: String?): RetirementSnapshot? {
      if (raw == null || raw.length > 48) return null
      val fields = raw.split('|')
      if (fields.size != 3) return null
      val pending = fields[0].toIntOrNull()?.takeIf { it in 0..16 } ?: return null
      val cleared = fields[1].toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE - pending } ?: return null
      val status = Maintenance.entries.firstOrNull { it.name == fields[2] } ?: return null
      return RetirementSnapshot(pending, cleared, status)
    }
  }
}
