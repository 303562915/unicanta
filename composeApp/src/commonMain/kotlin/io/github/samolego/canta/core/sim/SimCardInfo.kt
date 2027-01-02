package io.github.samolego.canta.core.sim

/** A physical/logical SIM slot and the override values currently reported by Android. */
data class SimCardInfo(
    val slot: Int,
    val subId: Int,
    val carrierName: String,
    val currentConfig: Map<String, String> = emptyMap(),
)
