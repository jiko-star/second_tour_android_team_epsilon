package ru.nto.guestmanagement.mobile.ui.list

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.RequestStatus
import ru.nto.guestmanagement.mobile.data.RequestSummary
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.data.formatDate
import ru.nto.guestmanagement.mobile.data.formatInterval
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.TestIds
import ru.nto.guestmanagement.mobile.ui.common.StatusLabel
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel
import ru.nto.guestmanagement.mobile.ui.refresh.RefreshGate
import ru.nto.guestmanagement.mobile.ui.refresh.ResumeEffect

private data class ListUiState(
    val items: List<RequestSummary>? = null,
    val filter: RequestStatus? = null,
    val loading: Boolean = false,
    val initialError: Boolean = false,
    val offline: Boolean = false,
    val sessionExpired: Boolean = false,
    val logoutRequested: Boolean = false,
)

private class ListViewModel(private val container: AppContainer) : ViewModel() {
    var state by mutableStateOf(ListUiState())
        private set

    private val api = RequestsApi(container.httpClient)
    private val gate = RefreshGate()

    fun refresh() {
        gate.launch(viewModelScope) {
            val code = container.session.current()
            if (code == null) {
                state = state.copy(sessionExpired = true, loading = false)
                return@launch
            }
            state = state.copy(loading = true, initialError = false)
            when (val result = api.list(code, state.filter)) {
                is ApiResult.Success<List<RequestSummary>> -> state = state.copy(
                    items = result.value,
                    loading = false,
                    initialError = false,
                    offline = false,
                )
                ApiResult.Unauthorized -> {
                    container.session.clear()
                    state = state.copy(sessionExpired = true, loading = false)
                }
                else -> state = if (state.items == null) {
                    state.copy(initialError = true, offline = false, loading = false)
                } else {
                    state.copy(initialError = false, offline = true, loading = false)
                }
            }
        }
    }

    fun selectFilter(status: RequestStatus?) {
        if (state.filter == status) return
        state = state.copy(filter = status)
        // Фильтр меняет запрос: текущую загрузку прерываем, чтобы ответ соответствовал выбору.
        gate.cancel()
        refresh()
    }

    fun logout() {
        viewModelScope.launch {
            container.session.clear()
            state = state.copy(logoutRequested = true)
        }
    }
}

/**
 * Список заявок: фильтры, порядок как у API, пустое состояние, ошибки и «Нет связи»,
 * ручное обновление, перечитывание при возврате на экран и выход.
 */
@Composable
fun RequestListScreen(
    container: AppContainer,
    onOpenDetails: (Long) -> Unit,
    onAddRequest: () -> Unit,
    onLogout: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val vm = containerViewModel { ListViewModel(container) }
    val state = vm.state

    ResumeEffect { vm.refresh() }

    LaunchedEffect(state.sessionExpired) {
        if (state.sessionExpired) onSessionExpired()
    }
    LaunchedEffect(state.logoutRequested) {
        if (state.logoutRequested) onLogout()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.list_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = vm::logout,
                modifier = Modifier.testTag(TestIds.REQUESTS_LOGOUT),
            ) {
                Text(stringResource(R.string.action_logout))
            }
        }

        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = vm::refresh,
                modifier = Modifier.testTag(TestIds.REQUESTS_REFRESH),
            ) {
                Text(stringResource(R.string.action_refresh))
            }
            Button(
                onClick = onAddRequest,
                modifier = Modifier.testTag(TestIds.REQUESTS_ADD),
            ) {
                Text(stringResource(R.string.action_add))
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterOption(
                selected = state.filter == null,
                label = stringResource(R.string.filter_all),
                tag = TestIds.REQUESTS_FILTER_ALL,
                onClick = { vm.selectFilter(null) },
            )
            FilterOption(
                selected = state.filter == RequestStatus.PENDING,
                label = stringResource(R.string.filter_pending),
                tag = TestIds.REQUESTS_FILTER_PENDING,
                onClick = { vm.selectFilter(RequestStatus.PENDING) },
            )
            FilterOption(
                selected = state.filter == RequestStatus.APPROVED,
                label = stringResource(R.string.filter_approved),
                tag = TestIds.REQUESTS_FILTER_APPROVED,
                onClick = { vm.selectFilter(RequestStatus.APPROVED) },
            )
            FilterOption(
                selected = state.filter == RequestStatus.REJECTED,
                label = stringResource(R.string.filter_rejected),
                tag = TestIds.REQUESTS_FILTER_REJECTED,
                onClick = { vm.selectFilter(RequestStatus.REJECTED) },
            )
            FilterOption(
                selected = state.filter == RequestStatus.CANCELLED,
                label = stringResource(R.string.filter_cancelled),
                tag = TestIds.REQUESTS_FILTER_CANCELLED,
                onClick = { vm.selectFilter(RequestStatus.CANCELLED) },
            )
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val items = state.items
            if (items == null) {
                if (state.initialError) {
                    Text(
                        text = stringResource(R.string.list_error),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(16.dp)
                            .testTag(TestIds.REQUESTS_ERROR),
                    )
                } else {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (state.offline) {
                        Text(
                            text = stringResource(R.string.offline),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .testTag(TestIds.REQUESTS_OFFLINE),
                        )
                    }
                    if (items.isEmpty()) {
                        Text(
                            text = stringResource(R.string.list_empty),
                            modifier = Modifier
                                .padding(16.dp)
                                .testTag(TestIds.REQUESTS_EMPTY),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 16.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                                RequestCard(
                                    item = item,
                                    index = index,
                                    onOpen = { onOpenDetails(item.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterOption(
    selected: Boolean,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun RequestCard(
    item: RequestSummary,
    index: Int,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TestIds.requestsPos(index))
            .pointerInput(item.id) {
                detectTapGestures(onTap = { onOpen() })
            }
            .semantics { onClick { onOpen(); true } },
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = item.fullName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(TestIds.REQUEST_NAME),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatDate(item.validFrom),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(TestIds.REQUEST_DATE),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatInterval(item.validFrom, item.validTo),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(TestIds.REQUEST_TIME),
                )
                Spacer(Modifier.weight(1f))
                StatusLabel(item.status, tag = TestIds.REQUEST_STATUS)
            }
        }
    }
}
