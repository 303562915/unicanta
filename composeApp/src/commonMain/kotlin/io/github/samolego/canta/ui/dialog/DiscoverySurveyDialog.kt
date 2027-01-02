package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.discovery_survey_body
import io.github.samolego.canta.generated.resources.discovery_survey_coolapk
import io.github.samolego.canta.generated.resources.discovery_survey_douyin
import io.github.samolego.canta.generated.resources.discovery_survey_friend
import io.github.samolego.canta.generated.resources.discovery_survey_link_hint
import io.github.samolego.canta.generated.resources.discovery_survey_other
import io.github.samolego.canta.generated.resources.discovery_survey_title
import io.github.samolego.canta.generated.resources.discovery_survey_skip
import io.github.samolego.canta.generated.resources.discovery_survey_submit
import io.github.samolego.canta.ui.component.CantaDialog
import io.ktor.http.Url
import org.jetbrains.compose.resources.stringResource

private data class SourceOption(val id: String, val label: String)

@Composable
fun DiscoverySurveyDialog(
    onSubmit: (source: String, link: String) -> Unit,
    onSkip: () -> Unit,
) {
    val options = listOf(
        SourceOption("douyin", stringResource(Res.string.discovery_survey_douyin)),
        SourceOption("coolapk", stringResource(Res.string.discovery_survey_coolapk)),
        SourceOption("friend", stringResource(Res.string.discovery_survey_friend)),
        SourceOption("other", stringResource(Res.string.discovery_survey_other)),
    )
    var selected by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    val needsLink = selected == "douyin" || selected == "other"
    val trimmedLink = link.trim()
    val validLink = trimmedLink.isEmpty() || runCatching {
        val url = Url(trimmedLink)
        url.protocol.name in setOf("http", "https") && url.host.isNotBlank()
    }.getOrDefault(false)

    CantaDialog(
        onDismissRequest = onSkip,
        title = stringResource(Res.string.discovery_survey_title),
        widthFraction = 0.92f,
        scrollable = true,
        buttons = {
            TextButton(onClick = onSkip) { Text(stringResource(Res.string.discovery_survey_skip)) }
            TextButton(
                enabled = selected.isNotEmpty() && validLink,
                onClick = { onSubmit(selected, if (needsLink) trimmedLink else "") },
            ) { Text(stringResource(Res.string.discovery_survey_submit)) }
        },
    ) {
        Text(stringResource(Res.string.discovery_survey_body))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.RadioButton) { selected = option.id }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected == option.id, onClick = { selected = option.id })
                    Text(option.label)
                }
            }
        }
        if (needsLink) {
            OutlinedTextField(
                value = link,
                onValueChange = { link = it.take(500) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.discovery_survey_link_hint)) },
                singleLine = true,
                isError = !validLink,
            )
        }
    }
}
