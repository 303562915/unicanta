package io.github.samolego.canta.core.sim

enum class SimBlock { NO_RUNTIME, NO_PERMISSION, NO_SIM, READ_FAILED }

sealed interface SimSlots {
    data class Loaded(val slots: List<SimCardInfo>) : SimSlots
    data class Blocked(val reason: SimBlock) : SimSlots
}

sealed interface SimWrite {
    data object Ok : SimWrite
    data class Refused(val message: String) : SimWrite
}

expect object SimCarrierConfig {
    suspend fun slots(): SimSlots
    suspend fun apply(subId: Int, countryIso: String?, carrierName: String?): SimWrite
    suspend fun reset(subId: Int): SimWrite
    suspend fun requestAccess(): Boolean
}
