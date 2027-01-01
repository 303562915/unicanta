package io.github.samolego.canta.util

internal actual inline fun <T> platformSynchronized(lock: Any, block: () -> T): T = block()
