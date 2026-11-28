package ru.nto.guestmanagement.mobile.ui.refresh

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Защита от параллельных обновлений: пока текущая задача активна, новые запуски игнорируются. */
class RefreshGate {
    private var current: Job? = null

    fun launch(scope: CoroutineScope, block: suspend () -> Unit): Job? {
        if (current?.isActive == true) return null

        var started: Job? = null
        started = scope.launch {
            try {
                block()
            } finally {
                if (current === started) current = null
            }
        }
        current = started
        return started
    }

    fun cancel() {
        current?.cancel()
        current = null
    }
}
