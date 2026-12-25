package io.github.samolego.canta.data.haoka

import kotlin.test.Test
import kotlin.test.assertEquals

class Md5Test {
    @Test
    fun matchesStandardVectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", md5Hex(""))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", md5Hex("abc"))
        assertEquals("089b4943ea034acfa445d050c7913e55", md5Hex("中文测试"))
    }
}
