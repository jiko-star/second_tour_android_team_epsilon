package ru.nto.guestmanagement.mobile.ui.refresh

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Вызывает [onResume] при первом открытии экрана и при каждом последующем возврате на него,
 * включая возврат из фона.
 */
@Composable
fun ResumeEffect(onResume: () -> Unit) {
    val latest = rememberUpdatedState(onResume)
    val owner = LocalLifecycleOwner.current

    DisposableEffect(owner) {
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_RESUME) latest.value()
            }
        }
        owner.lifecycle.addObserver(observer)

        // Если экран уже находится в RESUMED в момент подписки, это первое открытие.
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            latest.value()
        }

        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}
