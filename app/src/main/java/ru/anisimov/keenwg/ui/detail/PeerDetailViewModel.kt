package ru.anisimov.keenwg.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import ru.anisimov.keenwg.data.AddResult
import ru.anisimov.keenwg.data.RouterMutationError
import ru.anisimov.keenwg.data.ServiceLocator
import ru.anisimov.keenwg.domain.model.Peer
import ru.anisimov.keenwg.domain.model.ServerSettings
import ru.anisimov.keenwg.domain.model.PeerStats
import ru.anisimov.keenwg.domain.model.AccessPolicy
import ru.anisimov.keenwg.data.collector.HistoryRange
import ru.anisimov.keenwg.data.collector.HistoryException
import ru.anisimov.keenwg.data.collector.HistoryFailure
import ru.anisimov.keenwg.data.collector.PeerId
import ru.anisimov.keenwg.ui.util.startForegroundRefresh
import ru.anisimov.keenwg.R

interface PeerDetailPeerGateway {
    fun cached(publicKey: String): Peer? = null
    suspend fun list(settings: ServerSettings): List<Peer>
    suspend fun rename(settings: ServerSettings, publicKey: String, name: String) = Unit
    suspend fun setEnabled(settings: ServerSettings, publicKey: String, enabled: Boolean) = Unit
    suspend fun regenerate(settings: ServerSettings, publicKey: String): AddResult = throw UnsupportedOperationException()
    suspend fun remove(settings: ServerSettings, publicKey: String) = Unit
    suspend fun confFor(publicKey: String): String? = null
    suspend fun accessPolicy(publicKey: String): AccessPolicy? = null
}

fun interface PeerDetailSettingsGateway {
    suspend fun settings(): ServerSettings
}

fun interface PeerDetailStatsGateway {
    suspend fun history(
        settings: ServerSettings,
        publicKey: String,
        range: PeerHistoryRange,
        now: Long,
    ): PeerStats
}

fun interface PeerDetailClock {
    fun now(): Long
}

enum class PeerHistoryRange { DAY, WEEK, MONTH }

enum class PeerHistoryError {
    PROTECTED_ACCESS_REQUIRED,
    UPDATE_COMPONENT,
    RECONNECT,
    UNSUPPORTED_RESPONSE,
    UNAVAILABLE,
}

data class PeerDetailUiState(
    val peer: Peer? = null,
    val initialLoading: Boolean = true,
    val refreshing: Boolean = false,
    val notFound: Boolean = false,
    val loadErrorResource: Int? = null,
    val refreshErrorResource: Int? = null,
    val operation: String? = null,
    val conf: String? = null,
    val showPublicSettings: Boolean = false,
    val selectedRange: PeerHistoryRange = PeerHistoryRange.DAY,
    val stats: PeerStats? = null,
    val historyLoading: Boolean = false,
    val historyRefreshing: Boolean = false,
    val historyError: PeerHistoryError? = null,
    val historyLastUpdated: Long? = null,
    val accessPolicy: AccessPolicy? = null,
    val historySuppressed: Boolean = false,
    val observedAtEpochSeconds: Long = 0,
)

sealed interface PeerDetailEffect {
    data class NavigateToPeer(val newPublicKey: String) : PeerDetailEffect
}

class PeerDetailViewModel @JvmOverloads constructor(
    private val savedStateHandle: SavedStateHandle,
    private val peerGateway: PeerDetailPeerGateway = servicePeerGateway(),
    private val settingsGateway: PeerDetailSettingsGateway = PeerDetailSettingsGateway {
        ServiceLocator.settingsStore.settings.first()
    },
    private val statsGateway: PeerDetailStatsGateway = serviceStatsGateway(),
    private val clock: PeerDetailClock = PeerDetailClock { System.currentTimeMillis() / 1000L },
) : ViewModel() {
    private val peerRefreshMutex = Mutex()
    private val statsRefreshMutex = Mutex()
    private val _state = MutableStateFlow(PeerDetailUiState())
    val state: StateFlow<PeerDetailUiState> = _state.asStateFlow()

    val pendingNavigation: StateFlow<String?> = savedStateHandle.getStateFlow(PENDING_NAVIGATION_KEY, null)
    val effects: Flow<PeerDetailEffect> = pendingNavigation.filterNotNull().map(PeerDetailEffect::NavigateToPeer)

    fun load(publicKey: String): Job = viewModelScope.launch { performLoad(publicKey) }

    fun refreshStats(publicKey: String): Job = viewModelScope.launch { performStatsRefresh(publicKey) }

    fun selectRange(publicKey: String, range: PeerHistoryRange): Job {
        if (_state.value.selectedRange == range) return refreshStats(publicKey)
        _state.value = _state.value.copy(
            selectedRange = range,
            stats = null,
            historyLoading = true,
            historyRefreshing = false,
            historyError = null,
            historyLastUpdated = null,
        )
        return viewModelScope.launch { performStatsRefresh(publicKey, waitForPrevious = true) }
    }

    fun startForegroundRefresh(publicKey: String): Job = viewModelScope.startForegroundRefresh(
        rciRefresh = { performLoad(publicKey) },
        historyRefresh = { performStatsRefresh(publicKey) },
    )

    private suspend fun performLoad(publicKey: String) {
        if (!peerRefreshMutex.tryLock()) return
        try {
        val cached = _state.value.peer ?: peerGateway.cached(publicKey)
        _state.value = _state.value.copy(
            peer = cached,
            initialLoading = cached == null,
            refreshing = cached != null,
            notFound = false,
            loadErrorResource = null,
            refreshErrorResource = null,
        )
        runCatching {
            val settings = settingsGateway.settings()
            val peer = peerGateway.list(settings).firstOrNull { it.publicKey == publicKey }
            val policy = peer?.let { peerGateway.accessPolicy(publicKey) }
            Triple(peer, policy, clock.now())
        }.onSuccess { (peer, policy, observedAt) ->
            _state.value = _state.value.copy(
                peer = peer,
                initialLoading = false,
                refreshing = false,
                notFound = peer == null,
                accessPolicy = policy,
                historySuppressed = policy?.historyEnabled == false,
                observedAtEpochSeconds = observedAt,
            )
        }.onFailure { error ->
            _state.value = _state.value.copy(
                initialLoading = false,
                refreshing = false,
                loadErrorResource = if (cached == null) R.string.peer_error_load else null,
                refreshErrorResource = if (cached != null) R.string.peer_error_refresh else null,
            )
        }
        } finally {
            peerRefreshMutex.unlock()
        }
    }

    private suspend fun performStatsRefresh(publicKey: String, waitForPrevious: Boolean = false) {
        if (_state.value.historySuppressed) {
            _state.value = _state.value.copy(historyLoading = false, historyRefreshing = false, historyError = null)
            return
        }
        if (waitForPrevious) {
            statsRefreshMutex.lock()
        } else if (!statsRefreshMutex.tryLock()) {
            return
        }
        try {
            val before = _state.value
            val cached = before.stats
            val requestedRange = before.selectedRange
            val keepErrorMounted = cached == null && before.historyError != null
            _state.value = _state.value.copy(
                historyLoading = cached == null && !keepErrorMounted,
                historyRefreshing = cached != null || keepErrorMounted,
                historyError = before.historyError.takeIf { keepErrorMounted },
            )
            runCatching {
                statsGateway.history(
                    settingsGateway.settings(),
                    publicKey,
                    requestedRange,
                    clock.now(),
                )
            }.onSuccess { stats ->
                if (_state.value.selectedRange == requestedRange) {
                    _state.value = _state.value.copy(
                        stats = stats,
                        historyLoading = false,
                        historyRefreshing = false,
                        historyError = null,
                        historyLastUpdated = clock.now(),
                    )
                }
            }.onFailure { error ->
                if (_state.value.selectedRange == requestedRange) {
                    _state.value = _state.value.copy(
                        historyLoading = false,
                        historyRefreshing = false,
                        historyError = peerHistoryError(error),
                    )
                }
            }
        } finally {
            statsRefreshMutex.unlock()
        }
    }

    fun rename(publicKey: String, name: String) = act("rename") { settings ->
        peerGateway.rename(settings, publicKey, name)
        reloadPeer(settings, publicKey)
    }

    fun setEnabled(publicKey: String, enabled: Boolean) = act("set-enabled") { settings ->
        peerGateway.setEnabled(settings, publicKey, enabled)
        reloadPeer(settings, publicKey)
    }

    fun regenerate(publicKey: String) = viewModelScope.launch {
        _state.value = _state.value.copy(operation = "regenerate", refreshErrorResource = null)
        runCatching {
            val settings = settingsGateway.settings()
            val result = peerGateway.regenerate(settings, publicKey)
            _state.value = _state.value.copy(peer = result.peer, conf = result.conf)
            savedStateHandle[PENDING_NAVIGATION_KEY] = result.peer.publicKey
        }.onFailure { error ->
            if (error is RouterMutationError.LocalFinalization && error.newPublicKey != null) {
                savedStateHandle[PENDING_NAVIGATION_KEY] = error.newPublicKey
            }
            _state.value = _state.value.copy(refreshErrorResource = R.string.peer_error_operation)
        }
        _state.value = _state.value.copy(operation = null)
    }

    fun delete(publicKey: String, onDone: () -> Unit) = viewModelScope.launch {
        _state.value = _state.value.copy(operation = "delete", refreshErrorResource = null)
        runCatching {
            peerGateway.remove(settingsGateway.settings(), publicKey)
        }.onSuccess { onDone() }.onFailure { error ->
            _state.value = _state.value.copy(refreshErrorResource = R.string.peer_error_operation)
        }
        _state.value = _state.value.copy(operation = null)
    }

    fun showConf(publicKey: String) = viewModelScope.launch {
        val conf = try { peerGateway.confFor(publicKey) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { null }
        if (_state.value.peer?.publicKey != publicKey) return@launch
        _state.value = _state.value.copy(
            conf = conf,
            showPublicSettings = conf == null,
            refreshErrorResource = null,
        )
    }

    fun clearConf() {
        _state.value = _state.value.copy(conf = null, showPublicSettings = false)
    }

    fun acknowledgeNavigation(publicKey: String) {
        if (pendingNavigation.value == publicKey) savedStateHandle[PENDING_NAVIGATION_KEY] = null
    }

    private suspend fun reloadPeer(settings: ServerSettings, publicKey: String) {
        _state.value = _state.value.copy(
            peer = peerGateway.list(settings).firstOrNull { it.publicKey == publicKey },
        )
    }

    private fun act(name: String, block: suspend (ServerSettings) -> Unit) = viewModelScope.launch {
        _state.value = _state.value.copy(operation = name, refreshErrorResource = null)
        runCatching { block(settingsGateway.settings()) }
            .onFailure { _state.value = _state.value.copy(refreshErrorResource = R.string.peer_error_operation) }
        _state.value = _state.value.copy(operation = null)
    }
}

private fun servicePeerGateway(): PeerDetailPeerGateway = object : PeerDetailPeerGateway {
    override fun cached(publicKey: String) =
        ServiceLocator.repository.cachedPeers.value.firstOrNull { it.publicKey == publicKey }
    override suspend fun list(settings: ServerSettings) = ServiceLocator.repository.list(settings)
    override suspend fun rename(settings: ServerSettings, publicKey: String, name: String) =
        ServiceLocator.repository.rename(settings, publicKey, name)
    override suspend fun setEnabled(settings: ServerSettings, publicKey: String, enabled: Boolean) =
        ServiceLocator.repository.setEnabled(settings, publicKey, enabled)
    override suspend fun regenerate(settings: ServerSettings, publicKey: String) =
        ServiceLocator.repository.regenerate(settings, publicKey)
    override suspend fun remove(settings: ServerSettings, publicKey: String) =
        ServiceLocator.repository.remove(settings, publicKey)
    override suspend fun confFor(publicKey: String) = ServiceLocator.repository.confFor(publicKey)
    override suspend fun accessPolicy(publicKey: String) = ServiceLocator.repository.accessPolicyFor(publicKey)
}

private fun serviceStatsGateway() = PeerDetailStatsGateway { settings, publicKey, range, now ->
    val ids = historyPeerIds(
        settings.interfaceId,
        publicKey,
        ServiceLocator.lineageStore.idsFor(publicKey),
    )
    ServiceLocator.statsGateway.history(ids, historyRange(range, now), now)
}

internal fun historyPeerIds(interfaceId: String, publicKey: String, lineageIds: List<String>): List<String> =
    (lineageIds + PeerId.compute(interfaceId, publicKey)).distinct()

internal fun historyRange(range: PeerHistoryRange, now: Long): HistoryRange {
    val safeTo = now.coerceAtLeast(1L)
    val seconds = when (range) {
        PeerHistoryRange.DAY -> 86_400L
        PeerHistoryRange.WEEK -> 7L * 86_400L
        PeerHistoryRange.MONTH -> 30L * 86_400L
    }
    return HistoryRange(
        from = (safeTo - seconds).coerceAtLeast(0),
        to = safeTo,
        resolution = if (range == PeerHistoryRange.DAY) "raw" else "1h",
    )
}

internal fun peerHistoryError(error: Throwable): PeerHistoryError = when ((error as? HistoryException)?.reason) {
    HistoryFailure.PROTECTED_ACCESS_REQUIRED -> PeerHistoryError.PROTECTED_ACCESS_REQUIRED
    HistoryFailure.UPDATE_COMPONENT -> PeerHistoryError.UPDATE_COMPONENT
    HistoryFailure.RECONNECT -> PeerHistoryError.RECONNECT
    HistoryFailure.UNSUPPORTED_RESPONSE -> PeerHistoryError.UNSUPPORTED_RESPONSE
    HistoryFailure.UNAVAILABLE, null -> PeerHistoryError.UNAVAILABLE
}

private const val PENDING_NAVIGATION_KEY = "pending_peer_navigation_public_key"
