package ru.nto.guestmanagement.mobile.ui.login

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.TestIds
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel

private const val MESSAGE_UNKNOWN_CODE = "Неверный код"
private const val MESSAGE_NETWORK = "Нет связи с сервером. Попробуйте ещё раз"
private const val MESSAGE_OTHER = "Не удалось войти. Попробуйте ещё раз"

private val codeRegex = Regex("^[A-Za-z0-9]{4}$")

private data class LoginUiState(
    val code: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val checked: Boolean = false,
    val resume: Boolean = false,
)

private class LoginViewModel(private val container: AppContainer) : ViewModel() {
    var state by mutableStateOf(LoginUiState())
        private set

    private val api = RequestsApi(container.httpClient)

    init {
        // Сохранённый код пропускает вход: повторный /auth не выполняется.
        viewModelScope.launch {
            val saved = container.session.current()
            state = if (saved != null) state.copy(checked = true, resume = true)
            else state.copy(checked = true)
        }
    }

    fun setCode(value: String) {
        state = state.copy(code = value, error = null)
    }

    fun submit() {
        if (state.loading) return
        val code = state.code
        if (!codeRegex.matches(code)) return

        state = state.copy(loading = true, error = null)
        viewModelScope.launch {
            when (val result = api.auth(code)) {
                is ApiResult.Success<*> -> {
                    container.session.save(code)
                    state = state.copy(loading = false, resume = true)
                }
                ApiResult.Unauthorized -> state = state.copy(
                    loading = false,
                    error = MESSAGE_UNKNOWN_CODE,
                )
                ApiResult.Network -> state = state.copy(loading = false, error = MESSAGE_NETWORK)
                else -> state = state.copy(loading = false, error = MESSAGE_OTHER)
            }
        }
    }
}

/**
 * Экран входа: код сотрудника, запрос `/api/{code}/auth`, сохранение кода в `container.session`,
 * пропуск входа при сохранённом коде и сообщение «Сессия завершена» при [sessionExpired].
 */
@Composable
fun LoginScreen(container: AppContainer, sessionExpired: Boolean, onLoggedIn: () -> Unit) {
    val vm = containerViewModel { LoginViewModel(container) }
    val state = vm.state

    val skipInput = state.resume && !sessionExpired

    LaunchedEffect(skipInput) {
        if (skipInput) onLoggedIn()
    }

    // Пока читаем сохранённый код, вход не показываем: при сохранённом коде он не должен мелькать.
    if (!state.checked || skipInput) return

    val codeValid = codeRegex.matches(state.code)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Text(
            text = stringResource(R.string.login_title),
            style = MaterialTheme.typography.headlineMedium,
        )

        Spacer(Modifier.height(24.dp))

        if (sessionExpired) {
            Text(
                text = stringResource(R.string.login_session_expired),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(TestIds.AUTH_SESSION_EXPIRED),
            )
            Spacer(Modifier.height(8.dp))
        }

        OutlinedTextField(
            value = state.code,
            onValueChange = vm::setCode,
            label = { Text(stringResource(R.string.login_code_label)) },
            singleLine = true,
            isError = state.error != null,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestIds.AUTH_CODE),
        )

        state.error?.let { message ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(TestIds.AUTH_ERROR),
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = vm::submit,
                enabled = codeValid && !state.loading,
                modifier = Modifier.testTag(TestIds.AUTH_SUBMIT),
            ) {
                Text(stringResource(R.string.login_submit))
            }
            if (state.loading) {
                Spacer(Modifier.width(12.dp))
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .testTag(TestIds.AUTH_LOADING),
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}
