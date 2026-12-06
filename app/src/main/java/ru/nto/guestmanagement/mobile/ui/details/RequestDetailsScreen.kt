package ru.nto.guestmanagement.mobile.ui.details

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.data.RequestDetails
import ru.nto.guestmanagement.mobile.data.RequestStatus
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.data.formatDateTime
import ru.nto.guestmanagement.mobile.ui.TestIds
import ru.nto.guestmanagement.mobile.ui.common.StatusLabel
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel
import ru.nto.guestmanagement.mobile.ui.refresh.RefreshGate
import ru.nto.guestmanagement.mobile.ui.refresh.ResumeEffect

private data class DetailsUiState(
    val details: RequestDetails? = null,
    val initialError: String? = null,
    val offline: Boolean = false,
    val loading: Boolean = false,
    val confirmCancel: Boolean = false,
    val cancelLoading: Boolean = false,
    val cancelError: String? = null,
    val sessionExpired: Boolean = false,
)

private class DetailsViewModel(
    private val container: AppContainer,
    private val requestId: Long,
) : ViewModel() {
    var state by mutableStateOf(DetailsUiState())
        private set

    private val api = RequestsApi(container.httpClient)
    private val gate = RefreshGate()

    fun load() {
        gate.launch(viewModelScope) {
            val code = container.session.current() ?: return@launch
            state = state.copy(loading = true)
            when (val result = api.get(code, requestId)) {
                is ApiResult.Success<RequestDetails> -> state = state.copy(
                    details = result.value,
                    initialError = null,
                    offline = false,
                    loading = false,
                )
                ApiResult.Unauthorized -> {
                    container.session.clear()
                    state = state.copy(sessionExpired = true, loading = false)
                }
                else -> {
                    val message = loadError(result)
                    state = if (state.details == null) {
                        state.copy(initialError = message, offline = false, loading = false)
                    } else {
                        state.copy(initialError = null, offline = true, loading = false)
                    }
                }
            }
        }
    }

    fun askCancel() {
        state = state.copy(confirmCancel = true)
    }

    fun dismissCancel() {
        state = state.copy(confirmCancel = false)
    }

    fun confirmCancel() {
        val current = state.details ?: return
        if (current.status != RequestStatus.PENDING || state.cancelLoading) return

        state = state.copy(confirmCancel = false, cancelLoading = true)
        viewModelScope.launch {
            val code = container.session.current()
            if (code == null) {
                state = state.copy(cancelLoading = false)
                return@launch
            }
            when (val result = api.cancel(code, requestId)) {
                is ApiResult.Success<RequestDetails> -> state = state.copy(
                    details = result.value,
                    cancelError = null,
                    cancelLoading = false,
                )
                is ApiResult.Conflict -> {
                    state = state.copy(
                        cancelError = "Заявка уже рассмотрена",
                        cancelLoading = false,
                    )
                    gate.cancel()
                    load()
                }
                ApiResult.Unauthorized -> {
                    container.session.clear()
                    state = state.copy(sessionExpired = true, cancelLoading = false)
                }
                else -> state = state.copy(
                    cancelError = "Не удалось отменить заявку",
                    cancelLoading = false,
                )
            }
        }
    }

    private fun loadError(result: ApiResult<*>): String = when (result) {
        ApiResult.NotFound -> "Заявка не найдена"
        ApiResult.Network -> "Нет связи"
        is ApiResult.Failure -> result.message ?: "Ошибка сервера"
        else -> "Не удалось загрузить заявку"
    }
}

@Composable
fun RequestDetailsScreen(
    container: AppContainer,
    requestId: Long,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val vm = containerViewModel { DetailsViewModel(container, requestId) }
    val state = vm.state

    ResumeEffect { vm.load() }

    LaunchedEffect(state.sessionExpired) {
        if (state.sessionExpired) onSessionExpired()
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onBack,
                modifier = Modifier.testTag(TestIds.DETAILS_BACK),
            ) { Text("Назад") }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { vm.load() },
                modifier = Modifier.testTag(TestIds.DETAILS_REFRESH),
            ) { Text("Обновить") }
        }

        Spacer(Modifier.height(8.dp))

        state.cancelError?.let {
            Text(it, modifier = Modifier.testTag(TestIds.DETAILS_CANCEL_ERROR))
            Spacer(Modifier.height(8.dp))
        }

        val details = state.details
        if (details == null) {
            val error = state.initialError
            if (error != null) {
                Text(error, modifier = Modifier.testTag(TestIds.DETAILS_ERROR))
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.load() },
                    modifier = Modifier.testTag(TestIds.DETAILS_RETRY),
                ) { Text("Повторить") }
            } else if (state.loading) {
                CircularProgressIndicator()
            }
            return@Column
        }

        if (state.offline) {
            Text("Нет связи", modifier = Modifier.testTag(TestIds.DETAILS_OFFLINE))
            Spacer(Modifier.height(8.dp))
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLabel(details.status, tag = TestIds.DETAILS_STATUS)
            Spacer(Modifier.width(8.dp))
            if (details.status == RequestStatus.PENDING && !state.confirmCancel) {
                Button(
                    onClick = { vm.askCancel() },
                    enabled = !state.cancelLoading,
                    modifier = Modifier.testTag(TestIds.DETAILS_CANCEL),
                ) { Text("Отменить заявку") }
            }
        }

        Spacer(Modifier.height(8.dp))

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            DetailField("ID", details.id.toString(), TestIds.DETAILS_ID)
            DetailField("ФИО", details.fullName, TestIds.DETAILS_NAME)
            DetailField("Телефон", details.phone, TestIds.DETAILS_PHONE)
            details.organization?.let {
                DetailField("Организация", it, TestIds.DETAILS_ORGANIZATION)
            }
            DetailField("Цель", details.purpose, TestIds.DETAILS_PURPOSE)
            DetailField("Начало", formatDateTime(details.validFrom), TestIds.DETAILS_VALID_FROM)
            DetailField("Окончание", formatDateTime(details.validTo), TestIds.DETAILS_VALID_TO)
            DetailField("Создана", formatDateTime(details.createdAt), TestIds.DETAILS_CREATED_AT)
            DetailField("Изменена", formatDateTime(details.updatedAt), TestIds.DETAILS_UPDATED_AT)
            if (details.status == RequestStatus.REJECTED) {
                DetailField(
                    "Комментарий охраны",
                    details.comment.orEmpty(),
                    TestIds.DETAILS_COMMENT,
                )
            }
        }
    }

    if (state.confirmCancel) {
        AlertDialog(
            onDismissRequest = { vm.dismissCancel() },
            title = { Text("Отменить заявку?") },
            text = { Text("Заявка будет отменена") },
            confirmButton = {
                TextButton(
                    onClick = { vm.confirmCancel() },
                    modifier = Modifier.testTag(TestIds.DETAILS_CANCEL_CONFIRM),
                ) { Text("Отменить заявку") }
            },
            dismissButton = {
                TextButton(
                    onClick = { vm.dismissCancel() },
                    modifier = Modifier.testTag(TestIds.DETAILS_CANCEL_DISMISS),
                ) { Text("Назад") }
            },
        )
    }
}

@Composable
private fun DetailField(label: String, value: String, tag: String) {
    Text(label, style = MaterialTheme.typography.labelSmall)
    Text(value, modifier = Modifier.testTag(tag))
    Spacer(Modifier.height(8.dp))
}
