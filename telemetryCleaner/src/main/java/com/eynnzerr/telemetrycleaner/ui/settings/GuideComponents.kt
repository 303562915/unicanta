package com.eynnzerr.telemetrycleaner.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eynnzerr.telemetrycleaner.R
import com.eynnzerr.telemetrycleaner.ui.components.PackageInfoCard
import com.eynnzerr.telemetrycleaner.ui.components.segmentedItemShape

/** A localized setup step and its live completion status. */
internal data class GuideStep(
    /** Heading for this part of setup. */
    @param:StringRes val title: Int,
    /** Instructions shown beside its status. */
    @param:StringRes val body: Int,
    /** Whether the service or preferences confirmed this step. */
    val complete: Boolean,
)

/** Shows what the selected service does and how far setup has progressed. */
@Composable
internal fun GuideProgress(dhizuku: Boolean, done: Int, total: Int) {
    PackageInfoCard(
        modifier = Modifier.padding(bottom = 12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(stringResource(R.string.guide_steps, done, total), style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(
            progress = { if (total > 0) done.toFloat() / total else 0f },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.16f),
        )
        Text(stringResource(if (dhizuku) R.string.guide_dhizuku_intro else R.string.guide_shizuku_intro),
            style = MaterialTheme.typography.bodyMedium)
    }
}

/** Keeps the call to action next to the first unfinished step. */
@Composable
internal fun GuideStepCard(step: GuideStep, index: Int, size: Int, action: @Composable () -> Unit) {
    PackageInfoCard(shape = segmentedItemShape(index, size)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                shape = CircleShape,
                color = if (step.complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                    if (step.complete) {
                        Icon(painterResource(R.drawable.ic_settings_check), stringResource(R.string.guide_ready), Modifier.size(18.dp))
                    } else {
                        Text((index + 1).toString(), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(step.title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(step.body), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                action()
            }
        }
    }
}

/** Draws a localized action in a setup step. */
@Composable
internal fun GuideAction(@StringRes label: Int, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick) { Text(stringResource(label)) }
}
