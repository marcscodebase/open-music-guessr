package com.openmusicguessr.app.core.common

import kotlinx.coroutines.CancellationException

/**
 * Like [runCatching], but never converts coroutine cancellation into a [Result.failure]. Swallowing
 * `CancellationException` would make a cancelled lookup look like a provider error and let the
 * caller continue with stale state.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Throwable) {
        Result.failure(error)
    }
