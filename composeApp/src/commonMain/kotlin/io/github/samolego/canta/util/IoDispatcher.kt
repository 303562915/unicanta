package io.github.samolego.canta.util

import kotlinx.coroutines.CoroutineDispatcher

/**
 * Dispatcher for shared persistence work.
 *
 * JVM targets retain the dedicated blocking-I/O pool. WebAssembly uses its
 * target-independent default dispatcher because it has no blocking I/O pool;
 * browser storage implementations remain non-blocking at the platform edge.
 */
internal expect val ioDispatcher: CoroutineDispatcher
