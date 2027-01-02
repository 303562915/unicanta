package io.github.samolego.canta.core.sim

actual object SimCarrierConfig {
    actual suspend fun slots(): SimSlots = SimSlots.Blocked(SimBlock.NO_RUNTIME)
    actual suspend fun apply(subId: Int, countryIso: String?, carrierName: String?): SimWrite =
        SimWrite.Refused("SIM carrier config is available on the phone itself")
    actual suspend fun reset(subId: Int): SimWrite =
        SimWrite.Refused("SIM carrier config is available on the phone itself")
    actual suspend fun requestAccess(): Boolean = false
}
