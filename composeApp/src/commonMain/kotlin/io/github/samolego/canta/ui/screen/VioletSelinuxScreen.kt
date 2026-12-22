package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.TweakRun
import io.github.samolego.canta.data.violet.VioletTools
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_busy
import io.github.samolego.canta.generated.resources.violet_selinux_current
import io.github.samolego.canta.generated.resources.violet_selinux_loading
import io.github.samolego.canta.generated.resources.violet_selinux_note
import io.github.samolego.canta.generated.resources.violet_selinux_title
import io.github.samolego.canta.generated.resources.violet_selinux_to_enforcing
import io.github.samolego.canta.generated.resources.violet_selinux_to_permissive
import io.github.samolego.canta.generated.resources.violet_selinux_unknown
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun VioletSelinuxScreen(
    handler: CantaHandler,
    onNavigateBack: () -> Unit,
) {
    var mode by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TweakRun?>(null) }
    val scope = rememberCoroutineScope()

    fun loadMode() {
        scope.launch {
            loading = true
            val run = handler.runTweakCommand(VioletTools.readSelinuxScript(), 30_000L)
            result = run
            mode = if (run.ok) VioletTools.selinuxMode(run.output) else null
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadMode() }

    val modeLabel = when (mode) {
        "enforcing" -> "Enforcing"
        "permissive" -> "Permissive"
        else -> stringResource(Res.string.violet_selinux_unknown)
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.violet_selinux_title),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VioletCard {
                Text(
                    text = if (loading) {
                        stringResource(Res.string.violet_selinux_loading)
                    } else {
                        stringResource(Res.string.violet_selinux_current, modeLabel)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                violetFailureMessage(result?.failure)?.let { failure ->
                    Text(text = failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                result?.let { VioletOutput(it.output) }
            }
            VioletCard {
                Button(
                    onClick = {
                        if (busy) return@Button
                        val enforce = mode == "permissive"
                        scope.launch {
                            busy = true
                            val run = handler.runTweakCommand(VioletTools.setSelinuxScript(enforce), 30_000L)
                            result = run
                            if (run.ok) mode = VioletTools.selinuxMode(run.output) ?: mode
                            busy = false
                        }
                    },
                    enabled = !loading && !busy && handler.supportsTweakCommands && (mode == "enforcing" || mode == "permissive"),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(
                        text = when (mode) {
                            "enforcing" -> stringResource(Res.string.violet_selinux_to_permissive)
                            "permissive" -> stringResource(Res.string.violet_selinux_to_enforcing)
                            else -> stringResource(Res.string.violet_selinux_unknown)
                        },
                    )
                }
                if (busy) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(text = stringResource(Res.string.violet_busy), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            VioletCard {
                Text(
                    text = stringResource(Res.string.violet_selinux_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
