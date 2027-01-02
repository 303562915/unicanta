package io.github.samolego.canta.ui.lock

import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.lg_self
import io.github.samolego.canta.generated.resources.lg_father
import io.github.samolego.canta.generated.resources.lg_mother
import io.github.samolego.canta.generated.resources.lg_spouse
import io.github.samolego.canta.generated.resources.lg_child
import org.jetbrains.compose.resources.StringResource

/**
 * The questions the start-up lock can ask, and the date that answers each of them.
 *
 * Every answer is a date written `YYYY-MM-DD`, which is why one input serves all of them: the
 * question only decides what the person is asked to remember, not what they type. A birthday is
 * the one date nobody has to look up, and "whose birthday" is what splits the plausible answers
 * apart — your own, your father's, your child's.
 *
 * The labels are the question as it reads on the lock screen, so they are written the way a
 * person asks it, not the way a form labels it.
 */
data class LaunchQuestion(val id: String, val labelRes: StringResource)

/** A lock in force: the question it asks and the date that answers it. */
data class LaunchGate(val question: LaunchQuestion, val answer: String)

/**
 * Five birthdays, which is enough for the phone in a household without turning the picker into a
 * form. Stored by [LaunchQuestion.id], never by index: adding a question in the middle must not
 * silently change what an existing install is being asked.
 */
val LAUNCH_QUESTIONS: List<LaunchQuestion> = listOf(
    LaunchQuestion("self_birthday", Res.string.lg_self),
    LaunchQuestion("father_birthday", Res.string.lg_father),
    LaunchQuestion("mother_birthday", Res.string.lg_mother),
    LaunchQuestion("spouse_birthday", Res.string.lg_spouse),
    LaunchQuestion("child_birthday", Res.string.lg_child),
)

/** The question with [id], or null when a stored id names one this build no longer has. */
fun launchQuestionOf(id: String): LaunchQuestion? = LAUNCH_QUESTIONS.firstOrNull { it.id == id }

/** Years the field accepts: before 1900 no living birthday is being typed, after 2100 it is a typo. */
private const val MIN_YEAR = 1900
private const val MAX_YEAR = 2100

/** Digits in a date without its separators. */
private const val BIRTHDAY_DIGITS = 8

/**
 * Turns eight digits (`20001101`) into the stored form `2000-11-01`, or answers null when the
 * digits are not a date at all — a month of 13, a 31st of February's shape, a year out of range.
 *
 * The day check is deliberately shallow: it rules out the typos (14 as a month, 45 as a day) and
 * leaves the rest alone, because this is a lock somebody has to still be able to answer, not a
 * calendar.
 */
fun normalizeBirthday(digits: String): String? {
    if (digits.length != BIRTHDAY_DIGITS || digits.any { it !in '0'..'9' }) return null
    val year = digits.substring(0, 4).toIntOrNull() ?: return null
    val month = digits.substring(4, 6).toIntOrNull() ?: return null
    val day = digits.substring(6, 8).toIntOrNull() ?: return null
    if (year !in MIN_YEAR..MAX_YEAR) return null
    if (month !in 1..12) return null
    if (day !in 1..31) return null
    return "${digits.substring(0, 4)}-${digits.substring(4, 6)}-${digits.substring(6, 8)}"
}

/**
 * True when [answer] is a stored date this lock can be answered with.
 *
 * Everything that reads the stored answer goes through this. A value that failed it — a file
 * edited by hand, an old four-digit lock, a format from some other build — must be treated as
 * "no lock" rather than as a question nobody can answer, because the one mistake this feature
 * cannot afford is locking the owner out of their own app for good.
 */
fun isUsableBirthday(answer: String): Boolean =
    answer.length == BIRTHDAY_DIGITS + 2 && normalizeBirthday(answer.filter { it in '0'..'9' }) == answer

/**
 * The lock a stored question and answer describe, or null when the pair is not usable.
 *
 * A question whose id this build does not know, or an answer that is not a date, both mean "no
 * lock": the pair is only a lock while it can actually be shown and actually be answered.
 */
fun launchGateOf(questionId: String, answer: String): LaunchGate? {
    val question = launchQuestionOf(questionId) ?: return null
    if (!isUsableBirthday(answer)) return null
    return LaunchGate(question, answer)
}

/** True when the eight digits typed on the lock screen answer [expected]. */
fun answersGate(digits: String, expected: String): Boolean =
    normalizeBirthday(digits) != null && normalizeBirthday(digits) == expected

/** Available local launch-unlock choices. The legacy birthday gate remains the default. */
enum class LaunchUnlockMode(val wire: String) {
    Legacy(""),
    Pattern("pattern"),
    Password("password"),
    Biometric("biometric");

    companion object {
        fun fromWire(value: String): LaunchUnlockMode = entries.firstOrNull { it.wire == value } ?: Legacy
    }
}

/** Nine-grid fixed-order pattern helpers. */
object LaunchPattern {
    const val MIN_LENGTH = 4

    /** Keeps only valid cells 1..9 and removes duplicates while preserving first-use order. */
    fun normalize(value: String): String = buildString {
        val seen = BooleanArray(10)
        for (ch in value) {
            val cell = ch - '0'
            if (cell in 1..9 && !seen[cell]) {
                seen[cell] = true
                append(ch)
            }
        }
    }

    fun isValid(value: String): Boolean {
        val normalized = normalize(value)
        return normalized == value && normalized.length in MIN_LENGTH..9
    }

    fun matches(typed: String, stored: String): Boolean = isValid(stored) && normalize(typed) == stored

    /** Canonical order of the fixed 3x3 grid, useful for UI and validation. */
    val cells: List<Char> = ('1'..'9').toList()
}

/** Local launch password hashing and verification. */
object LaunchPassword {
    const val MIN_LENGTH = 4
    private const val ITERATIONS = 100_000
    private const val SALT_BYTES = 16
    private const val VERSION = "pbkdf2-sha256"

    fun isValid(password: String): Boolean = password.length in MIN_LENGTH..128

    private const val ANDROID_WRAPPER = "keystore-aesgcm-v1"
    private var protectVerifierImpl: ((String) -> String?)? = null
    private var unwrapVerifierImpl: ((String) -> String?)? = null

    /** Android installs an AndroidKeyStore-backed protector during dependency attachment. */
    fun installVerifierProtector(protect: (String) -> String?, unwrap: (String) -> String?) {
        protectVerifierImpl = protect
        unwrapVerifierImpl = unwrap
    }

    /** Returns a verifier safe to persist; already wrapped input is passed through unchanged. */
    fun protectVerifier(verifier: String): String {
        if (verifier.startsWith("$ANDROID_WRAPPER\$")) return verifier
        if (!isLegacyVerifier(verifier)) return verifier
        return runCatching { protectVerifierImpl?.invoke(verifier) }.getOrNull() ?: verifier
    }

    /** Returns a self-describing verifier: PBKDF2 on non-Android, Keystore-wrapped PBKDF2 on Android. */
    fun hash(password: String, salt: ByteArray = randomSalt()): String {
        require(isValid(password)) { "password must be 4..128 characters" }
        require(salt.size >= SALT_BYTES) { "salt must be at least 16 bytes" }
        val legacy = "$VERSION\$$ITERATIONS\$${salt.toHex()}\$${derive(password, salt, ITERATIONS).toHex()}"
        return protectVerifier(legacy)
    }

    /** A legacy plain SHA-256 hex string is intentionally rejected. */
    fun isValidVerifier(verifier: String): Boolean {
        if (verifier.startsWith("$ANDROID_WRAPPER\$")) {
            val parts = verifier.split('$')
            if (parts.size != 3 || parts[0] != ANDROID_WRAPPER) return false
            val nonce = parts[1].hexToBytesOrNull() ?: return false
            val ciphertext = parts[2].hexToBytesOrNull() ?: return false
            if (nonce.size != 12 || ciphertext.size < 16) return false
            val legacy = runCatching { unwrapVerifierImpl?.invoke(verifier) }.getOrNull() ?: return false
            return isLegacyVerifier(legacy)
        }
        return isLegacyVerifier(verifier)
    }

    /** Kept as an alias for callers that still use the older name. */
    fun isValidHash(verifier: String): Boolean = isValidVerifier(verifier)

    fun matches(password: String, verifier: String): Boolean {
        if (!isValid(password) || !isValidVerifier(verifier)) return false
        val legacy = if (verifier.startsWith("$ANDROID_WRAPPER\$")) {
            runCatching { unwrapVerifierImpl?.invoke(verifier) }.getOrNull() ?: return false
        } else {
            verifier
        }
        if (!isLegacyVerifier(legacy)) return false
        val parts = legacy.split('$')
        val salt = parts[2].hexToBytesOrNull() ?: return false
        val expected = parts[3].hexToBytesOrNull() ?: return false
        val actual = derive(password, salt, parts[1].toInt())
        return constantTimeEquals(actual, expected)
    }

    private fun isLegacyVerifier(verifier: String): Boolean {
        val parts = verifier.split('$')
        if (parts.size != 4 || parts[0] != VERSION || parts[1].toIntOrNull() != ITERATIONS) return false
        val salt = parts[2].hexToBytesOrNull() ?: return false
        val expected = parts[3].hexToBytesOrNull() ?: return false
        return salt.size >= SALT_BYTES && expected.size == 32
    }

    private fun randomSalt(): ByteArray = ByteArray(SALT_BYTES).also { bytes ->
        platformSecureRandomBytes(bytes)
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray =
        platformPasswordDerive(password, salt, iterations)

    private fun ByteArray.toHex(): String = joinToString("") { byte -> ((byte.toInt() and 0xFF).toString(16)).padStart(2, '0') }

    private fun String.hexToBytesOrNull(): ByteArray? {
        if (length % 2 != 0 || any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

internal expect fun platformPasswordDerive(password: String, salt: ByteArray, iterations: Int): ByteArray

internal expect fun platformSecureRandomBytes(bytes: ByteArray)

/** Usable launch configuration after applying backward-compatible defaults and validation. */
data class LaunchUnlockConfig(
    val mode: LaunchUnlockMode,
    val pattern: String = "",
    val passwordVerifier: String = "",
) {
    val isUsable: Boolean
        get() = when (mode) {
            LaunchUnlockMode.Legacy, LaunchUnlockMode.Biometric -> true
            LaunchUnlockMode.Pattern -> LaunchPattern.isValid(pattern)
            LaunchUnlockMode.Password -> LaunchPassword.isValidVerifier(passwordVerifier)
        }
}

/** Builds a launch config from persisted fields; malformed opt-in values fall back to legacy. */
fun launchUnlockConfigOf(mode: String, pattern: String, passwordVerifier: String): LaunchUnlockConfig {
    val selected = LaunchUnlockMode.fromWire(mode.trim().lowercase())
    val config = LaunchUnlockConfig(selected, LaunchPattern.normalize(pattern), passwordVerifier.trim())
    return if (config.isUsable) config else LaunchUnlockConfig(LaunchUnlockMode.Legacy)
}
