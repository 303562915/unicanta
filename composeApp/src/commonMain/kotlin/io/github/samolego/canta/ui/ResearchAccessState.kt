package io.github.samolego.canta.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.samolego.canta.data.community.ResearchAccess
import io.github.samolego.canta.data.community.ResearchApp
import io.github.samolego.canta.data.community.ResearchInvitation
import io.github.samolego.canta.data.community.ResearchStatus
import io.github.samolego.canta.data.CantaSettings
import io.github.samolego.canta.ui.navigation.Screen
import io.github.samolego.canta.util.Identity
import io.ktor.client.HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One account in this navigation session. The preview stays in the application form. */
internal class ResearchAccessState(
    private val api: ResearchAccess,
    private val token: String,
    initialRestricted: Boolean = false,
    initialStatus: ResearchStatus? = null,
    private val saveRestricted: suspend (Boolean) -> Unit = {},
    private val saveStatus: suspend (ResearchStatus) -> Unit = {},
) {
    var status by mutableStateOf(initialStatus)
        private set
    var restricted by mutableStateOf(initialRestricted)
        private set
    var emailBound by mutableStateOf<Boolean?>(null)
        private set
    var emailLoadFailed by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var accessDenied by mutableStateOf(false)
        private set
    var retryCount by mutableIntStateOf(0)
        private set
    var invitation by mutableStateOf<ResearchInvitation?>(null)
        private set
    var invitationLoading by mutableStateOf(false)
        private set
    var invitationLoadFailed by mutableStateOf(false)
        private set

    val hasAccess: Boolean get() = !accessDenied && (!restricted || status == ResearchStatus.APPROVED)

    private val requests = Mutex()
    private val configRequests = Mutex()

    fun retry() {
        retryCount++
    }

    suspend fun refreshConfig() = configRequests.withLock {
        val result = api.fetchEntryRestricted() ?: return@withLock
        restricted = result
        saveRestricted(result)
    }

    suspend fun refreshEmail() {
        emailLoadFailed = false
        val result = api.fetchVerifiedEmail(token)
        emailLoadFailed = result == null
        emailBound = result
    }

    suspend fun refresh() = requests.withLock {
        loadFailed = false
        val result = api.fetchResearchStatusResult(token)
        loadFailed = result.status == null && !result.denied
        // An outage must not revoke a previously confirmed approval or reopen a pending form.
        if (result.denied) {
            accessDenied = true
            status = ResearchStatus.LOCKED
            invitation = null
            saveStatus(ResearchStatus.LOCKED)
        } else if (result.status != null) {
            accessDenied = false
            status = result.status
            saveStatus(result.status)
        }
    }

    suspend fun canReadMaterials(): Boolean {
        if (!hasAccess) refresh()
        return hasAccess
    }

    suspend fun submit(apps: List<ResearchApp>): Boolean = requests.withLock {
        if (status != ResearchStatus.LOCKED && status != ResearchStatus.ELIGIBLE &&
            status != ResearchStatus.REJECTED) return@withLock false
        val result = api.submitResearchApplication(token, apps) ?: run {
            refreshEmail()
            return@withLock false
        }
        status = result
        accessDenied = false
        saveStatus(result)
        result == ResearchStatus.PENDING || result == ResearchStatus.APPROVED
    }

    suspend fun refreshInvitation() = requests.withLock {
        invitationLoading = true
        invitationLoadFailed = false
        try {
            val result = api.fetchResearchInvitation(token)
            invitationLoadFailed = result == null
            if (result != null) invitation = result
        } finally {
            invitationLoading = false
        }
    }

    suspend fun redeemInvitation(code: String): Boolean = requests.withLock {
        val result = api.redeemResearchInvitation(token, code) ?: return@withLock false
        status = result
        accessDenied = false
        saveStatus(result)
        loadFailed = false
        invitation = null
        invitationLoadFailed = false
        true
    }
}

@Composable
internal fun rememberResearchAccess(
    client: HttpClient,
    identity: Identity,
    route: String?,
    visible: Boolean,
    settings: CantaSettings,
): ResearchAccessState {
    val state = remember(client, identity, settings) {
        ResearchAccessState(
            ResearchAccess(client), identity.token,
            initialRestricted = settings.researchEntryRestrictedNow,
            initialStatus = ResearchStatus.APPROVED.takeIf {
                identity.owner.isNotBlank() && settings.researchApprovedOwnerNow == identity.owner
            },
            saveRestricted = settings::setResearchEntryRestricted,
            saveStatus = { status ->
                settings.setResearchApprovedOwner(if (status == ResearchStatus.APPROVED) identity.owner else "")
            },
        )
    }
    LaunchedEffect(state, visible) {
        if (visible) while (true) {
            state.refreshConfig()
            delay(60_000L)
        }
    }
    val checking = visible && when (route) {
        Screen.Mine.route, Screen.ResearchApplication.route, Screen.ResearchInvitation.route -> true
        Screen.Favorites.route, Screen.Airports.route, Screen.AirportDetail.route, Screen.AirportComment.route -> true
        else -> false
    }
    if (checking) {
        LaunchedEffect(state, route, state.retryCount) { state.refresh() }
        if (route != Screen.Mine.route && route != Screen.ResearchInvitation.route && !state.hasAccess) {
            LaunchedEffect(state, route, state.retryCount) { state.refreshEmail() }
        }
        if (route == Screen.ResearchInvitation.route) {
            LaunchedEffect(state) { state.refreshInvitation() }
        }
        if (state.status == ResearchStatus.PENDING) {
            LaunchedEffect(state) {
                while (state.status == ResearchStatus.PENDING) {
                    delay(5_000L)
                    state.refresh()
                }
            }
        }
    }
    return state
}
