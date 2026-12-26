package io.github.samolego.canta.ui.lock

/** How the airport page asks for local authentication. */
enum class AirportAuthMethod(val wire: String) {
    Biometric("biometric"),
    Password("password");

    companion object {
        fun fromWire(value: String): AirportAuthMethod? =
            entries.firstOrNull { it.wire == value.trim().lowercase() }
    }
}

/**
 * Resolves the stored choice. Older 4.3.64 installs only had a password verifier, so keep using
 * that password when no explicit method was saved; fresh installs start from the system method.
 */
fun airportAuthMethodOf(stored: String, passwordVerifier: String): AirportAuthMethod =
    AirportAuthMethod.fromWire(stored)
        ?: if (LaunchPassword.isValidVerifier(passwordVerifier)) AirportAuthMethod.Password else AirportAuthMethod.Biometric
