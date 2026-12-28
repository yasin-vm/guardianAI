package com.guardianai.app.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Lightweight in-process signal emitted when a new safety/flagged/payment/zone
 * FCM alert arrives, so ParentHomeScreen auto-refreshes without manual pull/refresh.
 */
object AlertRefreshSignal {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events = _events.asSharedFlow()

    fun notifyAlertReceived() {
        _events.tryEmit(Unit)
    }
}
