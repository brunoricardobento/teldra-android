package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.CodeOutcome
import com.drdisagree.teledrive.domain.repository.IncomingKeyRequest
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.repository.KeyRequestState
import com.drdisagree.teledrive.domain.repository.KeyRequestTicket
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.UserNotices
import com.drdisagree.teledrive.presentation.common.resolve
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.key_code_close
import com.drdisagree.teledrive.resources.key_code_expired
import com.drdisagree.teledrive.resources.key_code_field
import com.drdisagree.teledrive.resources.key_code_incomplete
import com.drdisagree.teledrive.resources.key_code_open
import com.drdisagree.teledrive.resources.key_code_opened
import com.drdisagree.teledrive.resources.key_code_wrong
import com.drdisagree.teledrive.resources.key_recover_ask_again
import com.drdisagree.teledrive.resources.key_recover_ask_button
import com.drdisagree.teledrive.resources.key_recover_ask_text
import com.drdisagree.teledrive.resources.key_recover_ask_title
import com.drdisagree.teledrive.resources.key_recover_cancel_request
import com.drdisagree.teledrive.resources.key_recover_choose
import com.drdisagree.teledrive.resources.key_recover_code_text
import com.drdisagree.teledrive.resources.key_recover_code_title
import com.drdisagree.teledrive.resources.key_recover_declined
import com.drdisagree.teledrive.resources.key_recover_expired
import com.drdisagree.teledrive.resources.key_recover_failed
import com.drdisagree.teledrive.resources.key_recover_none_text
import com.drdisagree.teledrive.resources.key_recover_none_title
import com.drdisagree.teledrive.resources.key_recover_received
import com.drdisagree.teledrive.resources.key_recover_title
import com.drdisagree.teledrive.resources.key_recover_title_any
import com.drdisagree.teledrive.resources.key_recover_waiting
import com.drdisagree.teledrive.resources.key_request_accept
import com.drdisagree.teledrive.resources.key_request_check_code
import com.drdisagree.teledrive.resources.key_request_decline
import com.drdisagree.teledrive.resources.key_request_declined_here
import com.drdisagree.teledrive.resources.key_request_explain
import com.drdisagree.teledrive.resources.key_request_from_pc
import com.drdisagree.teledrive.resources.key_request_from_phone
import com.drdisagree.teledrive.resources.key_request_sent
import com.drdisagree.teledrive.resources.key_request_title
import com.drdisagree.teledrive.resources.key_request_valid_until
import com.drdisagree.teledrive.resources.key_still_locked
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pedido do Bruno (20/12): quando a frase não abre a chave (ou se escolhe «Esqueci a frase»),
 * a app sugere logo as formas de recuperar, como o PC: o código de recuperação, pedir a chave a
 * outro aparelho que a tem (o PC ou outro telemóvel, com Aceitar/Recusar) e, por fim, o aviso de
 * que sem nada disto os ficheiros não abrem.
 *
 * `chatId` null = o disco principal. `reason` = porque se abriu (frase errada, ficheiros ainda fechados).
 */
data class RecoverPrompt(val chatId: Long?, val reason: UiText? = null)

/** Ponto único: qualquer ecrã pede a caixa «Recuperar a chave»; o [KeyRecoveryHost] mostra-a. */
class KeyRecoveryCenter {
    private val _prompt = MutableStateFlow<RecoverPrompt?>(null)
    val prompt: StateFlow<RecoverPrompt?> = _prompt.asStateFlow()

    fun open(prompt: RecoverPrompt) {
        _prompt.value = prompt
    }

    fun close() {
        _prompt.value = null
    }
}

/**
 * Depois de uma chave abrir: relê de raiz os discos em causa (só assim a contagem dos ficheiros
 * fechados desce: as leituras parciais nunca a baixam) e, se ainda houver ficheiros fechados,
 * diz quantos e abre a caixa «Recuperar a chave». Fora do ecrã: sair dele não interrompe.
 *
 * Era a causa do aviso «22 ficheiros com outra chave» que nunca desaparecia: a mensagem dizia
 * «chave restaurada» logo que QUALQUER cópia abria (por exemplo a da Chave TeleDrive), e só o
 * disco principal era relido.
 */
internal fun checkStillLocked(
    syncRepository: SyncRepository,
    settingsRepository: SettingsRepository,
    recovery: KeyRecoveryCenter,
    chatId: Long?
) {
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        val prefs = settingsRepository.preferences.first()
        val chats = chatId?.let { listOf(it) }
            ?: (listOfNotNull(prefs.storageChatId) + prefs.extraActiveChats).distinct()
        for (chat in chats) runCatching { syncRepository.fullResyncChannel(chat) }
        val counts = syncRepository.lockedFileCounts.first()
        val still = chats.firstOrNull { (counts[it] ?: 0) > 0 } ?: return@launch
        val n = counts[still] ?: 0
        recovery.open(RecoverPrompt(still, UiText.PluralResource(Res.plurals.key_still_locked, n, n)))
    }
}

sealed interface AskState {
    data object Idle : AskState
    data object Sending : AskState
    data class Waiting(val ticket: KeyRequestTicket) : AskState
    data class Done(val message: UiText, val retry: Boolean) : AskState
}

class KeyRecoveryViewModel(
    private val keyBackupRepository: KeyBackupRepository,
    private val syncRepository: SyncRepository,
    private val settingsRepository: SettingsRepository,
    private val channelRepository: ChannelRepository,
    private val telegramClient: TelegramClient,
    private val recovery: KeyRecoveryCenter,
    private val notices: UserNotices
) : ViewModel() {

    val prompt: StateFlow<RecoverPrompt?> = recovery.prompt

    val diskNames: StateFlow<Map<Long, String>> = channelRepository.observeChannels()
        .map { list -> list.associate { it.chatId to it.displayName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _codeWorking = MutableStateFlow(false)
    val codeWorking: StateFlow<Boolean> = _codeWorking.asStateFlow()
    private val _codeError = MutableStateFlow<UiText?>(null)
    val codeError: StateFlow<UiText?> = _codeError.asStateFlow()

    private val _ask = MutableStateFlow<AskState>(AskState.Idle)
    val ask: StateFlow<AskState> = _ask.asStateFlow()
    private var askJob: Job? = null

    /** Pedidos de outros aparelhos à espera de Aceitar/Recusar neste. */
    private val _incoming = MutableStateFlow<IncomingKeyRequest?>(null)
    val incoming: StateFlow<IncomingKeyRequest?> = _incoming.asStateFlow()
    private val _answering = MutableStateFlow(false)
    val answering: StateFlow<Boolean> = _answering.asStateFlow()
    private var watchJob: Job? = null

    fun dismiss() {
        val waiting = _ask.value as? AskState.Waiting
        askJob?.cancel()
        if (waiting != null) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { keyBackupRepository.cancelKeyRequest(waiting.ticket) }
        }
        _ask.value = AskState.Idle
        _codeError.value = null
        recovery.close()
    }

    fun useCode(code: String) {
        if (_codeWorking.value) return
        _codeWorking.value = true
        _codeError.value = null
        viewModelScope.launch {
            val result = keyBackupRepository.useCode(code)
            _codeWorking.value = false
            when (result) {
                is AppResult.Failure -> _codeError.value = result.error.toUiText()
                is AppResult.Success -> when (val outcome = result.value) {
                    is CodeOutcome.Opened -> {
                        if (!outcome.teldraKey) settingsRepository.update { it.copy(keyBackupCreated = true) }
                        val chat = recovery.prompt.value?.chatId ?: outcome.chatId
                        dismiss()
                        notices.post(UiText.Resource(Res.string.key_code_opened))
                        checkStillLocked(syncRepository, settingsRepository, recovery, chat)
                    }
                    CodeOutcome.Incomplete -> _codeError.value = UiText.Resource(Res.string.key_code_incomplete)
                    CodeOutcome.Expired -> _codeError.value = UiText.Resource(Res.string.key_code_expired)
                    CodeOutcome.WrongCode -> _codeError.value = UiText.Resource(Res.string.key_code_wrong)
                }
            }
        }
    }

    /** Publica o pedido e vê de 4 em 4 s se o outro aparelho já respondeu (no máximo 10 minutos). */
    fun askOtherDevice() {
        if (_ask.value is AskState.Sending || _ask.value is AskState.Waiting) return
        val chat = recovery.prompt.value?.chatId
        _ask.value = AskState.Sending
        askJob?.cancel()
        askJob = viewModelScope.launch {
            val ticket = when (val r = keyBackupRepository.createKeyRequest(chat)) {
                is AppResult.Success -> r.value
                is AppResult.Failure -> {
                    _ask.value = AskState.Done(r.error.toUiText(), retry = true)
                    return@launch
                }
            }
            _ask.value = AskState.Waiting(ticket)
            while (isActive) {
                delay(ASK_POLL_MS)
                val state = (keyBackupRepository.checkKeyRequest(ticket) as? AppResult.Success)?.value ?: continue
                when (state) {
                    KeyRequestState.Waiting -> continue
                    is KeyRequestState.Received -> {
                        if (!state.teldraKey) settingsRepository.update { it.copy(keyBackupCreated = true) }
                        _ask.value = AskState.Idle
                        recovery.close()
                        notices.post(UiText.Resource(Res.string.key_recover_received))
                        checkStillLocked(syncRepository, settingsRepository, recovery, ticket.chatId)
                    }
                    KeyRequestState.Declined -> _ask.value = AskState.Done(UiText.Resource(Res.string.key_recover_declined), true)
                    KeyRequestState.Expired -> _ask.value = AskState.Done(UiText.Resource(Res.string.key_recover_expired), true)
                    KeyRequestState.Failed -> _ask.value = AskState.Done(UiText.Resource(Res.string.key_recover_failed), true)
                }
                break
            }
        }
    }

    fun cancelAsk() {
        val waiting = _ask.value as? AskState.Waiting
        askJob?.cancel()
        _ask.value = AskState.Idle
        if (waiting != null) viewModelScope.launch { keyBackupRepository.cancelKeyRequest(waiting.ticket) }
    }

    /**
     * Com a app à vista: procura pedidos de outros aparelhos de 30 em 30 s (uma leitura das 30
     * mensagens mais recentes de cada disco de que este aparelho tem a chave).
     */
    fun setForeground(visible: Boolean) {
        watchJob?.cancel()
        if (!visible) return
        watchJob = viewModelScope.launch {
            while (isActive) {
                if (_incoming.value == null && telegramClient.authState.value == TelegramAuthState.Ready) {
                    _incoming.value = runCatching { keyBackupRepository.incomingKeyRequests() }
                        .getOrDefault(emptyList()).firstOrNull()
                }
                delay(INCOMING_POLL_MS)
            }
        }
    }

    fun answer(accept: Boolean) {
        val request = _incoming.value ?: return
        if (_answering.value) return
        _answering.value = true
        viewModelScope.launch {
            val result = keyBackupRepository.answerKeyRequest(request, accept)
            _answering.value = false
            _incoming.value = null
            notices.post(
                when (result) {
                    is AppResult.Success -> UiText.Resource(if (accept) Res.string.key_request_sent else Res.string.key_request_declined_here)
                    is AppResult.Failure -> result.error.toUiText()
                }
            )
        }
    }

    fun dismissIncoming() {
        _incoming.value = null
    }

    private companion object {
        const val ASK_POLL_MS = 4_000L
        const val INCOMING_POLL_MS = 30_000L
    }
}

private fun hourOf(millis: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

/** No topo da app: a caixa «Recuperar a chave» e os pedidos de chave de outros aparelhos. */
@Composable
fun KeyRecoveryHost(foreground: Boolean, viewModel: KeyRecoveryViewModel = koinViewModel()) {
    androidx.compose.runtime.LaunchedEffect(foreground) { viewModel.setForeground(foreground) }
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    val names by viewModel.diskNames.collectAsStateWithLifecycle()
    val incoming by viewModel.incoming.collectAsStateWithLifecycle()
    prompt?.let { p ->
        val working by viewModel.codeWorking.collectAsStateWithLifecycle()
        val error by viewModel.codeError.collectAsStateWithLifecycle()
        val ask by viewModel.ask.collectAsStateWithLifecycle()
        RecoverKeyDialog(
            diskName = p.chatId?.let { names[it] },
            reason = p.reason,
            codeWorking = working,
            codeError = error,
            ask = ask,
            onUseCode = viewModel::useCode,
            onAsk = viewModel::askOtherDevice,
            onCancelAsk = viewModel::cancelAsk,
            onDismiss = viewModel::dismiss
        )
    }
    if (prompt == null) {
        incoming?.let { request ->
            val answering by viewModel.answering.collectAsStateWithLifecycle()
            IncomingKeyRequestDialog(
                request = request,
                diskName = names[request.chatId] ?: "",
                working = answering,
                onAnswer = viewModel::answer,
                onDismiss = viewModel::dismissIncoming
            )
        }
    }
}

@Composable
fun RecoverKeyDialog(
    diskName: String?,
    reason: UiText?,
    codeWorking: Boolean,
    codeError: UiText?,
    ask: AskState,
    onUseCode: (String) -> Unit,
    onAsk: () -> Unit,
    onCancelAsk: () -> Unit,
    onDismiss: () -> Unit
) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (diskName != null) stringResource(Res.string.key_recover_title, diskName)
                else stringResource(Res.string.key_recover_title_any)
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                reason?.let {
                    Text(it.resolve(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    stringResource(Res.string.key_recover_choose),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                // 1. Código de recuperação (ou o de 8 de outro aparelho)
                Text(stringResource(Res.string.key_recover_code_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(Res.string.key_recover_code_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text(stringResource(Res.string.key_code_field)) },
                    singleLine = true,
                    isError = codeError != null,
                    supportingText = if (codeError != null) { { Text(codeError.resolve()) } } else null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = { onUseCode(code) },
                    enabled = !codeWorking && code.any { it.isLetterOrDigit() }
                ) { Text(stringResource(Res.string.key_code_open)) }
                Spacer(Modifier.height(8.dp))
                // 2. Pedir a outro aparelho (PC ou outro telemóvel)
                Text(stringResource(Res.string.key_recover_ask_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(Res.string.key_recover_ask_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                when (ask) {
                    AskState.Idle -> OutlinedButton(onClick = onAsk) { Text(stringResource(Res.string.key_recover_ask_button)) }
                    AskState.Sending -> OutlinedButton(onClick = {}, enabled = false) { Text(stringResource(Res.string.key_recover_ask_button)) }
                    is AskState.Waiting -> {
                        Text(
                            stringResource(Res.string.key_recover_waiting, hourOf(ask.ticket.expiresAtMillis)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            ask.ticket.code,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 28.sp,
                            letterSpacing = 4.sp
                        )
                        TextButton(onClick = onCancelAsk) { Text(stringResource(Res.string.key_recover_cancel_request)) }
                    }
                    is AskState.Done -> {
                        Text(ask.message.resolve(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        if (ask.retry) OutlinedButton(onClick = onAsk) { Text(stringResource(Res.string.key_recover_ask_again)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                // 3. Nada disto
                Text(stringResource(Res.string.key_recover_none_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(Res.string.key_recover_none_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.key_code_close)) } }
    )
}

@Composable
fun IncomingKeyRequestDialog(
    request: IncomingKeyRequest,
    diskName: String,
    working: Boolean,
    onAnswer: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.key_request_title)) },
        text = {
            Column {
                Text(
                    stringResource(
                        if (request.device == "android") Res.string.key_request_from_phone else Res.string.key_request_from_pc,
                        diskName
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(Res.string.key_request_check_code),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    request.code,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 28.sp,
                    letterSpacing = 4.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(Res.string.key_request_explain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(Res.string.key_request_valid_until, hourOf(request.expiresAtMillis)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }, enabled = !working) { Text(stringResource(Res.string.key_request_accept)) }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }, enabled = !working) { Text(stringResource(Res.string.key_request_decline)) }
        }
    )
}
