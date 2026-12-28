package com.guardianai.app.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Lightweight in-process signal notifying GuardianAccessibilityService to
 * immediately re-check the active foreground app after a policy sync completes.
 */
object PolicyRefreshSignal {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events = _events.asSharedFlow()

    fun notifyPoliciesUpdated() {
        _events.tryEmit(Unit)
    }
}
