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
import io.github.samolego.canta.data.community.ResearchStatus
import io.github.samolego.canta.ui.navigation.Screen
import io.github.samolego.canta.util.Identity
import io.ktor.client.HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One account in this navigation session. The preview stays in the application form. */
internal class ResearchAccessState(private val api: ResearchAccess, private val token: String) {
    var status by mutableStateOf<ResearchStatus?>(null)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var retryCount by mutableIntStateOf(0)
        private set

    private val requests = Mutex()

    fun retry() {
        if (loadFailed) retryCount++
    }

    suspend fun refresh() = requests.withLock {
        loadFailed = false
        val result = api.fetchResearchStatus(token)
        loadFailed = result == null
        // A temporary outage while waiting for review should keep the form closed and retry.
        if (result != null || status != ResearchStatus.PENDING) status = result
    }

    suspend fun canReadMaterials(): Boolean {
        if (status != ResearchStatus.APPROVED) refresh()
        return status == ResearchStatus.APPROVED
    }

    suspend fun submit(apps: List<ResearchApp>): Boolean = requests.withLock {
        if (status != ResearchStatus.ELIGIBLE && status != ResearchStatus.REJECTED) return@withLock false
        val result = api.submitResearchApplication(token, apps) ?: return@withLock false
        status = result
        result == ResearchStatus.PENDING || result == ResearchStatus.APPROVED
    }
}

@Composable
internal fun rememberResearchAccess(
    client: HttpClient,
    identity: Identity,
    route: String?,
    visible: Boolean,
): ResearchAccessState {
    val state = remember(client, identity) { ResearchAccessState(ResearchAccess(client), identity.token) }
    val checking = visible && when (route) {
        Screen.Mine.route, Screen.ResearchApplication.route -> true
        Screen.Favorites.route -> state.status != ResearchStatus.APPROVED
        Screen.Airports.route, Screen.AirportDetail.route, Screen.AirportComment.route ->
            state.status != ResearchStatus.APPROVED
        else -> false
    }
    if (checking) {
        LaunchedEffect(state, route, state.retryCount) { state.refresh() }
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
