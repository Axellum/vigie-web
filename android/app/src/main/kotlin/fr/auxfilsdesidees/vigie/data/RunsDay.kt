package fr.auxfilsdesidees.vigie.data

/*
 * A day on the runs of an area, from the advice of its hours: the runs left out and the first thing that leaves them out (the snow, the wind, then the sky), the
 * best time of each of the others, and those of the morning and of the afternoon.
 */

/** Why a run is left out of a whole day, in the order they are looked at. */
internal enum class RunStep {
  Snow,
  Wind,
  Sky,
}

internal class RunOut(val step: RunStep, val reason: RunReason)

/** The best time of a run: from an hour of the day to another, and what it is worth. */
internal class RunTime(val from: Int, val to: Int, val worth: Double)

/** [hours]: those left of it, with lifts to start from; [out]: the runs left out; [times]: the best time of the others; [judged]: how many runs something is known of. */
internal class RunsDay(val hours: List<RunsHour>, val out: Map<Run, RunOut>, val times: Map<Run, RunTime>, val morning: List<Run>, val afternoon: List<Run>, val judged: Int) {
  /** [runs] the best first at an hour of its [notes]; then those the day has a better hour for; those left out last, the longest first. */
  fun sorted(runs: Collection<Run>, notes: Map<Run, Double>, all: Map<Run, RunHourAdvice>): List<Run> {
    fun rank(r: Run): Int = if (r in out) 2 else if (r in notes) 0 else 1
    fun worth(r: Run): Double =
      when (rank(r)) {
        // What the map puts a halo on comes before the rest.
        0 -> notes.getValue(r) + r.lengthM / 500.0 + if (all[r]?.verdict == RunVerdict.Good) 1000 else 0
        1 -> (times[r]?.worth ?: -99.0) + r.lengthM / 900.0
        else -> r.lengthM.toDouble()
      }
    return runs.sortedWith(compareBy<Run> { rank(it) }.thenByDescending { worth(it) })
  }

  /** The step most of the runs left out stop at. */
  val mostly: RunStep?
    get() = out.values.groupingBy { it.step }.eachCount().maxByOrNull { it.value }?.key
}

/** [covers]: the snow along each run, where it is known. */
internal class RunsPlan(val hours: Map<Long, RunsAdvice>, val days: Map<Long, RunsDay>, val covers: Map<Run, RunCover>)

internal object RunsDays {
  private val MORNING = 9..11
  private val AFTERNOON = 13..15

  /** Under this note, a run is not named for a half of the day. */
  private const val LEAST = -8.0
  private const val NAMED = 3

  fun of(map: RunsMap, hours: List<RunsHour>, at: Map<Long, Map<Run, RunHourAdvice>>, notes: Map<Long, Map<Run, Double>>, covers: Map<Run, RunCover>): RunsDay {
    val out = LinkedHashMap<Run, RunOut>()
    val times = HashMap<Run, RunTime>()
    var judged = 0
    for (run in map.runs) {
      if (hours.isEmpty()) break
      val said = hours.mapNotNull { h -> at[h.ts]?.get(run)?.let { h to it } }
      val thin = covers[run]?.thin ?: 0.0
      if (thin > RunRule.THIN_SHARE) {
        // Its snow is known from its profile, even for a run without a stretch to read the weather on.
        out[run] = RunOut(RunStep.Snow, RunReason(RunReason.Kind.ThinSnow, (thin * 100).toInt()))
        judged++
        continue
      }
      if (said.isEmpty()) continue
      judged++
      val worst = said.map { (h, a) -> h to a.reasons.firstOrNull { it.kind.weight == RunReason.Weight.Bad } }
      val calm = worst.filter { it.second?.kind != RunReason.Kind.StrongGusts }
      // Hours may be missing from the forecast: a run is left out for what is said of it, never for a gap.
      val blown = worst.mapNotNull { it.second }.filter { it.kind == RunReason.Kind.StrongGusts }.maxByOrNull { it.value ?: 0 }
      if (blown != null && !enough(calm.map { it.first }, said.size)) {
        out[run] = RunOut(RunStep.Wind, blown)
        continue
      }
      val fine = calm.filter { it.second == null }.map { it.first }
      val reasons = worst.mapNotNull { it.second }
      if (reasons.isNotEmpty() && !enough(fine, said.size)) {
        val most = reasons.groupBy { it.kind }.maxBy { it.value.size }.value
        out[run] = RunOut(if (most.first().kind == RunReason.Kind.NoSnowBelow) RunStep.Snow else if (most.first().kind == RunReason.Kind.StrongGusts) RunStep.Wind else RunStep.Sky, most.first())
        continue
      }
      time(fine.associate { it.local to (notes[it.ts]?.get(run) ?: -99.0) })?.let { times[run] = it }
    }
    val named = HashSet<String>()
    fun half(of: IntRange): List<Run> {
      val these = hours.filter { it.local in of }
      if (these.isEmpty()) return emptyList()
      val sides = HashSet<String>()
      return map.runs
        .filter { it !in out && it.lengthM >= RunRule.LONG_ENOUGH_M && it.name !in named }
        .mapNotNull { r ->
          val worth = these.mapNotNull { notes[it.ts]?.get(r) }
          if (worth.size < minOf(2, these.size)) null else r to worth.average() + minOf(9.0, r.lengthM / 280.0)
        }
        .filter { it.second > LEAST }
        .sortedByDescending { it.second }
        .map { it.first }
        .filter { sides.add(it.view) }
        .take(NAMED)
        .onEach { named += it.name }
    }
    return RunsDay(hours, out, times, half(MORNING), half(AFTERNOON), judged)
  }

  /** Two hours running, or the one left of the day. */
  private fun enough(fine: List<RunsHour>, of: Int): Boolean = if (of < 2) fine.isNotEmpty() else fine.map { it.local }.zipWithNext().any { (a, b) -> b == a + 1 }

  /** The best two hours running, and those around them worth nearly as much. */
  private fun time(worth: Map<Int, Double>): RunTime? {
    val from = worth.keys.filter { it + 1 in worth }.maxByOrNull { worth.getValue(it) + worth.getValue(it + 1) } ?: return worth.entries.maxByOrNull { it.value }?.let { RunTime(it.key, it.key + 1, it.value) }
    val mean = (worth.getValue(from) + worth.getValue(from + 1)) / 2
    var a = from
    var b = from + 1
    while (worth[a - 1]?.let { it >= mean - 8 } == true) a--
    while (worth[b + 1]?.let { it >= mean - 8 } == true) b++
    return RunTime(a, b + 1, mean)
  }
}
