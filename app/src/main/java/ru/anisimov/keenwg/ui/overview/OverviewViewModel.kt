package ru.anisimov.keenwg.ui.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.anisimov.keenwg.data.ServiceLocator
import ru.anisimov.keenwg.data.capability.CapabilityRegistry
import ru.anisimov.keenwg.data.companion.CompanionClient
import ru.anisimov.keenwg.data.companion.CompanionEndpoint
import ru.anisimov.keenwg.data.companion.requireCompanionEndpoint
import ru.anisimov.keenwg.data.store.ActiveRouterProfile
import ru.anisimov.keenwg.domain.model.RouterProfilesState
import ru.anisimov.keenwg.ui.navigation.visibleTopLevelDestinations
import ru.anisimov.keenwg.R

class OverviewViewModel(
    private val profilesFlow: Flow<RouterProfilesState>,
    private val activeProfileFlow: Flow<ActiveRouterProfile?>,
    private val companion: CompanionClient,
    private val registry: CapabilityRegistry,
    private val xkeenNode: suspend (CompanionEndpoint) -> String?,
    private val selectProfile: suspend (String) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    constructor() : this(
        profilesFlow = ServiceLocator.routerProfileStore.state,
        activeProfileFlow = ServiceLocator.routerProfileStore.activeProfile,
        companion = ServiceLocator.companionClient,
        registry = ServiceLocator.capabilityRegistry,
        xkeenNode = { endpoint -> ServiceLocator.xkeenRepository.status(endpoint).active?.displayName },
        selectProfile = ServiceLocator.routerProfileStore::select,
    )

    private val _state = MutableStateFlow(OverviewState())
    val state: StateFlow<OverviewState> = _state.asStateFlow()
    private var current: Pair<RouterProfilesState, ActiveRouterProfile?>? = null
    private var refreshJob: Job? = null
    private var renderedProfile: ActiveRouterProfile? = null

    init {
        viewModelScope.launch {
            combine(profilesFlow, activeProfileFlow, ::Pair).collect { snapshot ->
                current = snapshot
                refresh()
            }
        }
    }

    fun refresh(): Job {
        refreshJob?.cancel()
        return viewModelScope.launch {
            current?.let { (profiles, active) -> load(profiles, active) }
        }.also { refreshJob = it }
    }

    fun selectProfile(id: String): Job = viewModelScope.launch(dispatcher) {
        val ready = current?.first as? RouterProfilesState.Ready ?: return@launch
        if (ready.profiles.none { it.id == id } || ready.selectedId == id) return@launch
        selectProfile.invoke(id)
    }

    private suspend fun load(profilesState: RouterProfilesState, active: ActiveRouterProfile?) = withContext(dispatcher) {
        when (profilesState) {
            RouterProfilesState.Loading -> _state.value = OverviewState()
            is RouterProfilesState.Locked -> _state.value = OverviewState(
                loading = false,
                health = OverviewHealth.LOCKED,
                messageResource = R.string.overview_message_storage_locked,
                mutationsEnabled = false,
                destinations = visibleTopLevelDestinations(null, locked = true),
            )
            is RouterProfilesState.Ready -> loadReady(profilesState, active)
        }
    }

    private suspend fun loadReady(state: RouterProfilesState.Ready, active: ActiveRouterProfile?) {
        val selected = state.profiles.firstOrNull { it.id == state.selectedId }
        if (selected == null || active?.profile?.id != selected.id) {
            _state.value = OverviewState(
                loading = false,
                health = OverviewHealth.SETUP_REQUIRED,
                profiles = state.profiles,
                selectedProfileId = state.selectedId,
                selectedProfileName = selected?.displayName,
                showProfileSelector = state.profiles.size > 1,
                messageResource = R.string.overview_message_profile_reconfigure,
                mutationsEnabled = false,
            )
            return
        }

        val optionalModules = registry.resolve(selected, active.secrets)
        val companionFields = listOf(selected.companionUrl, selected.certificatePin, active.secrets.companionToken)
        val companionComplete = companionFields.all { it.isNotBlank() }
        val companionPartial = companionFields.any { it.isNotBlank() } && !companionComplete
        val retainContent = renderedProfile == active && companionComplete &&
            _state.value.health in setOf(OverviewHealth.HEALTHY, OverviewHealth.DEGRADED)
        renderedProfile = active
        _state.value = if (retainContent) _state.value.copy(refreshing = true) else OverviewState(
            loading = companionComplete,
            health = when {
                companionComplete -> OverviewHealth.LOADING
                companionPartial -> OverviewHealth.SETUP_REQUIRED
                else -> OverviewHealth.SETUP_REQUIRED
            },
            profiles = state.profiles,
            selectedProfileId = selected.id,
            selectedProfileName = selected.displayName,
            showProfileSelector = state.profiles.size > 1,
            capabilities = optionalModules,
            destinations = visibleTopLevelDestinations(optionalModules, locked = false),
            messageResource = if (companionPartial) R.string.overview_message_setup_incomplete else null,
            mutationsEnabled = true,
        )

        var activeNode: String? = _state.value.activeXkeenNode
        var nodeUnavailable = false
        if (companionComplete) {
            activeNode = runCatching { xkeenNode(active.requireCompanionEndpoint()) }.getOrElse {
                if (it is CancellationException) throw it
                nodeUnavailable = true
                activeNode
            }
        }

        if (!companionComplete) {
            _state.value = _state.value.copy(
                loading = false,
                refreshing = false,
                activeXkeenNode = activeNode,
                messageResource = _state.value.messageResource
                    ?: if (nodeUnavailable) R.string.overview_message_xkeen_unavailable else null,
            )
            return
        }

        try {
            val companionDocument = companion.capabilities(selected, active.secrets.companionToken)
            val control = companion.routerHealth(selected, active.secrets.companionToken)
            // This endpoint observes past commands; it does not probe the router.
            // No recent command (unknown/stale) is not evidence of a failed connection.
            val controlUnavailable = control?.status == "unavailable"
            val merged = registry.resolve(selected, active.secrets, companionDocument)
            currentCoroutineContext().ensureActive()
            _state.value = _state.value.copy(
                loading = false,
                refreshing = false,
                health = if (controlUnavailable) OverviewHealth.DEGRADED else OverviewHealth.HEALTHY,
                capabilities = merged,
                destinations = visibleTopLevelDestinations(merged, locked = false),
                activeXkeenNode = activeNode,
                messageResource = when {
                    controlUnavailable -> R.string.overview_router_control_unavailable
                    nodeUnavailable -> R.string.overview_message_xkeen_unavailable
                    else -> null
                },
            )
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            currentCoroutineContext().ensureActive()
            _state.value = _state.value.copy(
                loading = false,
                refreshing = false,
                health = OverviewHealth.DEGRADED,
                activeXkeenNode = activeNode,
                messageResource = R.string.overview_message_channel_unavailable,
            )
        }
    }
}
