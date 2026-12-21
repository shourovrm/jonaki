package app.jonaki.core.balanceapi

/** One usage window of a plan: how much of it is used and when it starts again. */
data class PlanWindow(
    val lengthHours: Int,
    val usedPercent: Int,
    /** Null when the service does not say, for example for a window not yet begun. */
    val resetsAtMillis: Long?,
)
