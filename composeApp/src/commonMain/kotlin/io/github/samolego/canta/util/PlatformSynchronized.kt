package io.github.samolego.canta.util

/**
 * Non-suspending critical section for shared ordinary state.
 * JVM targets use the monitor; single-threaded Wasm executes the block directly.
 */
internal expect inline fun <T> platformSynchronized(lock: Any, block: () -> T): T
