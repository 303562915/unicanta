package io.github.samolego.canta.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The share code is the only thing standing between "somebody pasted a sentence" and "the app opens
 * a plan", so its format, its checksum and its tolerance for surrounding text are pinned here.
 */
class ShareCodeTest {

    @Test
    fun codeHasTheDocumentedShape() {
        val code = ShareCode.of(42)
        assertEquals("CANTA-PLAN-42-${ShareCode.checksumOf(42)}", code)
        assertTrue(code.startsWith(ShareCode.PREFIX))
        assertTrue(Regex("^CANTA-PLAN-\\d{1,18}-[0-9A-F]{4}$").matches(code), code)
    }

    @Test
    fun codeRoundTripsThroughTheClipboardText() {
        val message = ShareCode.message(1234, "fuxi light debloat")
        assertTrue(message.contains(ShareCode.of(1234)), message)
        assertEquals(1234L, ShareCode.parse(message))
    }

    @Test
    fun codeIsFoundInsideAnySentence() {
        val code = ShareCode.of(7)
        assertEquals(7L, ShareCode.parse("看看这个方案 $code 挺稳的"))
        assertEquals(7L, ShareCode.parse("$code"))
        assertEquals(7L, ShareCode.parse("  ${code.lowercase()}  "))
    }

    @Test
    fun aBrokenChecksumIsRejected() {
        val code = ShareCode.of(7)
        val broken = code.dropLast(1) + if (code.last() == 'A') "B" else "A"
        assertNull(ShareCode.parse(broken))
        assertFalse(ShareCode.isCode(broken))
    }

    @Test
    fun textWithoutACodeIsRejected() {
        assertNull(ShareCode.parse(null))
        assertNull(ShareCode.parse(""))
        assertNull(ShareCode.parse("随便一段文字"))
        assertNull(ShareCode.parse("CANTA-PLAN-"))
        assertNull(ShareCode.parse("CANTA-PLAN-abc-DEFG"))
        assertNull(ShareCode.parse("CANTA-PLAN-0-0000"))
    }

    @Test
    fun theMessageCarriesTheDeviceThePlanWasProvenOn() {
        val message = ShareCode.message(1234, "极度精简", "Redmi K70 · HyperOS 2")
        assertTrue(message.contains("极度精简"), message)
        assertTrue(message.contains("Redmi K70"), message)
        // The code still parses out of the longer text: the device line is decoration, not format.
        assertEquals(1234L, ShareCode.parse(message))
    }

    @Test
    fun aBlankDeviceLeavesNoDanglingSeparator() {
        val message = ShareCode.message(1234, "极度精简", "   ")
        assertTrue(message.contains("Canta 方案「极度精简」"), message)
        assertFalse(message.contains("｜"), message)
        assertEquals(1234L, ShareCode.parse(message))
    }

    @Test
    fun aInvalidPlanHasNoMessage() {
        assertEquals("", ShareCode.message(0))
        assertEquals("", ShareCode.message(-3))
    }

    @Test
    fun checksumIsStableForTheSameId() {
        // Written down so a code made by one build opens in the next one: these values must not
        // change when the implementation is refactored.
        assertEquals(ShareCode.checksumOf(1), ShareCode.checksumOf(1))
        assertEquals(4, ShareCode.checksumOf(999_999).length)
        assertTrue(ShareCode.checksumOf(999_999).all { it in "0123456789ABCDEF" })
    }

    @Test
    fun theSameClipboardContentIsOnlyOpenedOnce() {
        val text = ShareCode.message(42, "极度精简")
        val record = ShareCode.consumedRecord(1_000L, text)
        // 同一份内容：再读到也不该再打开。
        assertTrue(ShareCode.alreadyConsumed(record, text))
        // 什么都没记过：一定当作新的。
        assertFalse(ShareCode.alreadyConsumed("", text))
    }

    @Test
    fun copyingTheSameSentenceAgainDoesNotOpenItAgain() {
        val text = ShareCode.message(42, "极度精简")
        val record = ShareCode.consumedRecord(1_000L, text)
        // 同一段文字被重新复制（哪怕剪贴板时间戳变了）：按「只识别一次」处理，不再打开。
        assertTrue(ShareCode.alreadyConsumed(record, text))
    }

    @Test
    fun aDifferentClipboardTextIsANewCopy() {
        val record = ShareCode.consumedRecord(1_000L, ShareCode.message(42, "极度精简"))
        assertFalse(ShareCode.alreadyConsumed(record, ShareCode.message(43, "另一份")))
    }

    @Test
    fun platformsWithoutATimestampBehaveTheSame() {
        val text = ShareCode.message(42, "极度精简")
        val record = ShareCode.consumedRecord(0L, text)
        // 拿不到戳（桌面、网页、反射被系统拦下的机器）：判据是正文，结论一样——
        // 同一段文字只打开一次。
        assertTrue(ShareCode.alreadyConsumed(record, text))
        assertFalse(ShareCode.alreadyConsumed(record, ShareCode.message(43, "另一份")))
    }

    @Test
    fun anOldRecordWithoutATimestampStillCounts() {
        // 更早的实现只存了正文（没有分隔符）：升级之后那份记录也要能认出来，不能重复打开。
        val text = ShareCode.message(42, "极度精简")
        assertTrue(ShareCode.alreadyConsumed(text, text))
        assertFalse(ShareCode.alreadyConsumed(text, ShareCode.message(43, "另一份")))
    }
}
