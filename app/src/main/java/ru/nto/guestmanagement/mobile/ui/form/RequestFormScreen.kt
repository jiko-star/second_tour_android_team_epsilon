package ru.nto.guestmanagement.mobile.ui.form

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
import androidx.compose.material3.TextButton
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.CreateRequestBody
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.data.toApi
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.TestIds
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel

private const val MESSAGE_DATE = "Введите существующую дату в формате ДД.ММ.ГГГГ"
private const val MESSAGE_TIME_FROM_FORMAT = "Введите время начала в формате ЧЧ:ММ"
private const val MESSAGE_TIME_FROM_PAST = "Начало не может быть раньше текущего времени"
private const val MESSAGE_TIME_TO_FORMAT = "Введите время окончания в формате ЧЧ:ММ"
private const val MESSAGE_TIME_TO_ORDER = "Окончание должно быть позже начала"
private const val MESSAGE_FULL_NAME = "ФИО должно содержать от 5 до 150 символов"
private const val MESSAGE_PHONE = "Укажите телефон в формате +7XXXXXXXXXX"
private const val MESSAGE_ORGANIZATION = "Организация — не более 150 символов"
private const val MESSAGE_PURPOSE = "Цель должна содержать от 5 до 200 символов"
private const val MESSAGE_DUPLICATE = "На это время уже есть заявка для указанного телефона"
private const val MESSAGE_NETWORK = "Не удалось отправить заявку. Проверьте соединение и повторите попытку"

private val formDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)
private val formTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT)
private val phoneRegex = Regex("^\\+7\\d{10}$")

private data class FormErrors(
    val fullName: String? = null,
    val phone: String? = null,
    val organization: String? = null,
    val purpose: String? = null,
    val date: String? = null,
    val validFrom: String? = null,
    val validTo: String? = null,
) {
    fun hasAny(): Boolean =
        fullName != null || phone != null || organization != null || purpose != null ||
            date != null || validFrom != null || validTo != null
}

private data class FormUiState(
    val fullName: String = "",
    val phone: String = "",
    val organization: String = "",
    val purpose: String = "",
    val date: String = "",
    val timeFrom: String = "",
    val timeTo: String = "",
    val attempted: Boolean = false,
    val loading: Boolean = false,
    val clientErrors: FormErrors = FormErrors(),
    val serverErrors: Map<String, String> = emptyMap(),
    val commonError: String? = null,
    val created: Boolean = false,
    val sessionExpired: Boolean = false,
)

private class FormViewModel(private val container: AppContainer) : ViewModel() {
    var state by mutableStateOf(FormUiState())
        private set

    private val api = RequestsApi(container.httpClient)

    fun setFullName(value: String) = edit("fullName") { it.copy(fullName = value) }

    fun setPhone(value: String) = edit("phone") { it.copy(phone = value) }

    fun setOrganization(value: String) = edit("organization") { it.copy(organization = value) }

    fun setPurpose(value: String) = edit("purpose") { it.copy(purpose = value) }

    /** Ошибки `validFrom`/`validTo` от сервера правкой даты не сбрасываются. */
    fun setDate(value: String) = edit(null) { it.copy(date = value) }

    fun setTimeFrom(value: String) = edit("validFrom") { it.copy(timeFrom = value) }

    fun setTimeTo(value: String) = edit("validTo") { it.copy(timeTo = value) }

    private fun edit(serverKey: String?, transform: (FormUiState) -> FormUiState) {
        var next = transform(state)
        if (serverKey != null) next = next.copy(serverErrors = next.serverErrors - serverKey)
        if (next.attempted) next = next.copy(clientErrors = validate(next))
        state = next
    }

    fun submit() {
        if (state.loading || state.created || state.sessionExpired) return

        val errors = validate(state)
        if (errors.hasAny()) {
            state = state.copy(attempted = true, clientErrors = errors, commonError = null)
            return
        }

        val date = parseFormDate(state.date) ?: return
        val from = parseFormTime(state.timeFrom) ?: return
        val to = parseFormTime(state.timeTo) ?: return

        val body = CreateRequestBody(
            fullName = state.fullName.trim(),
            phone = state.phone.trim(),
            organization = state.organization.trim().ifEmpty { null },
            purpose = state.purpose.trim(),
            validFrom = LocalDateTime.of(date, from).toApi(),
            validTo = LocalDateTime.of(date, to).toApi(),
        )

        state = state.copy(
            attempted = true,
            loading = true,
            clientErrors = FormErrors(),
            serverErrors = emptyMap(),
            commonError = null,
        )

        viewModelScope.launch {
            val code = container.session.current()
            if (code == null) {
                state = state.copy(loading = false, sessionExpired = true)
                return@launch
            }
            when (val result = api.create(code, body)) {
                is ApiResult.Success<*> -> state = state.copy(loading = false, created = true)
                ApiResult.Unauthorized -> {
                    container.session.clear()
                    state = state.copy(loading = false, sessionExpired = true)
                }
                is ApiResult.FieldErrors -> state = state.copy(
                    loading = false,
                    serverErrors = result.errors,
                )
                is ApiResult.Conflict -> state = state.copy(
                    loading = false,
                    commonError = MESSAGE_DUPLICATE,
                )
                else -> state = state.copy(loading = false, commonError = MESSAGE_NETWORK)
            }
        }
    }

    private fun validate(s: FormUiState): FormErrors {
        val fullName = s.fullName.trim()
        val phone = s.phone.trim()
        val organization = s.organization.trim()
        val purpose = s.purpose.trim()

        val date = parseFormDate(s.date)
        val from = parseFormTime(s.timeFrom)
        val to = parseFormTime(s.timeTo)

        val fromDateTime = if (date != null && from != null) LocalDateTime.of(date, from) else null

        return FormErrors(
            fullName = if (fullName.length in 5..150) null else MESSAGE_FULL_NAME,
            phone = if (phoneRegex.matches(phone)) null else MESSAGE_PHONE,
            organization = if (organization.length <= 150) null else MESSAGE_ORGANIZATION,
            purpose = if (purpose.length in 5..200) null else MESSAGE_PURPOSE,
            date = if (date == null) MESSAGE_DATE else null,
            validFrom = when {
                from == null -> MESSAGE_TIME_FROM_FORMAT
                fromDateTime != null && fromDateTime.isBefore(container.timeProvider.now()) ->
                    MESSAGE_TIME_FROM_PAST
                else -> null
            },
            validTo = when {
                to == null -> MESSAGE_TIME_TO_FORMAT
                from != null && !to.isAfter(from) -> MESSAGE_TIME_TO_ORDER
                else -> null
            },
        )
    }

    private fun parseFormDate(value: String): LocalDate? =
        try {
            LocalDate.parse(value, formDateFormatter)
        } catch (e: DateTimeParseException) {
            null
        }

    private fun parseFormTime(value: String): LocalTime? =
        try {
            LocalTime.parse(value, formTimeFormatter)
        } catch (e: DateTimeParseException) {
            null
        }
}

/**
 * Форма новой заявки: поля, клиентская валидация (время «сейчас» — `container.timeProvider`),
 * ошибки сервера и защита от повторной отправки. После успеха вызывается [onCreated].
 */
@Composable
fun RequestFormScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onCreated: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val vm = containerViewModel { FormViewModel(container) }
    val state = vm.state

    LaunchedEffect(state.created) {
        if (state.created) onCreated()
    }
    LaunchedEffect(state.sessionExpired) {
        if (state.sessionExpired) onSessionExpired()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onBack,
                modifier = Modifier.testTag(TestIds.FORM_BACK),
            ) {
                Text(stringResource(R.string.action_back))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.form_title),
                style = MaterialTheme.typography.titleLarge,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            FormField(
                value = state.fullName,
                onValueChange = vm::setFullName,
                label = stringResource(R.string.form_full_name),
                tag = TestIds.FORM_FULL_NAME,
                error = state.serverErrors["fullName"] ?: state.clientErrors.fullName,
                errorTag = TestIds.FORM_ERROR_FULL_NAME,
            )
            FormField(
                value = state.phone,
                onValueChange = vm::setPhone,
                label = stringResource(R.string.form_phone),
                tag = TestIds.FORM_PHONE,
                error = state.serverErrors["phone"] ?: state.clientErrors.phone,
                errorTag = TestIds.FORM_ERROR_PHONE,
            )
            FormField(
                value = state.organization,
                onValueChange = vm::setOrganization,
                label = stringResource(R.string.form_organization),
                tag = TestIds.FORM_ORGANIZATION,
                error = state.serverErrors["organization"] ?: state.clientErrors.organization,
                errorTag = TestIds.FORM_ERROR_ORGANIZATION,
            )
            FormField(
                value = state.purpose,
                onValueChange = vm::setPurpose,
                label = stringResource(R.string.form_purpose),
                tag = TestIds.FORM_PURPOSE,
                error = state.serverErrors["purpose"] ?: state.clientErrors.purpose,
                errorTag = TestIds.FORM_ERROR_PURPOSE,
            )
            FormField(
                value = state.date,
                onValueChange = vm::setDate,
                label = stringResource(R.string.form_date),
                tag = TestIds.FORM_DATE,
                error = state.clientErrors.date,
                errorTag = TestIds.FORM_ERROR_DATE,
            )
            FormField(
                value = state.timeFrom,
                onValueChange = vm::setTimeFrom,
                label = stringResource(R.string.form_time_from),
                tag = TestIds.FORM_TIME_FROM,
                error = state.serverErrors["validFrom"] ?: state.clientErrors.validFrom,
                errorTag = TestIds.FORM_ERROR_VALID_FROM,
            )
            FormField(
                value = state.timeTo,
                onValueChange = vm::setTimeTo,
                label = stringResource(R.string.form_time_to),
                tag = TestIds.FORM_TIME_TO,
                error = state.serverErrors["validTo"] ?: state.clientErrors.validTo,
                errorTag = TestIds.FORM_ERROR_VALID_TO,
            )

            state.commonError?.let { message ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(TestIds.FORM_ERROR_COMMON),
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = vm::submit,
                    enabled = !state.loading,
                    modifier = Modifier.testTag(TestIds.FORM_SUBMIT),
                ) {
                    Text(stringResource(R.string.form_submit))
                }
                if (state.loading) {
                    Spacer(Modifier.width(12.dp))
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag(TestIds.FORM_LOADING),
                        strokeWidth = 2.dp,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    error: String?,
    errorTag: String,
) {
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            isError = error != null,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag),
        )
        if (error != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag(errorTag),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}
