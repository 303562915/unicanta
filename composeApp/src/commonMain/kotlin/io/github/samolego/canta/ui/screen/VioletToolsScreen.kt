package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_android_id_desc
import io.github.samolego.canta.generated.resources.violet_android_id_title
import io.github.samolego.canta.generated.resources.violet_device_spoof_desc
import io.github.samolego.canta.generated.resources.violet_device_spoof_title
import io.github.samolego.canta.generated.resources.violet_module_manager_desc
import io.github.samolego.canta.generated.resources.violet_module_manager_title
import io.github.samolego.canta.generated.resources.violet_partition_manager_desc
import io.github.samolego.canta.generated.resources.violet_partition_manager_title
import io.github.samolego.canta.generated.resources.violet_selinux_desc
import io.github.samolego.canta.generated.resources.violet_selinux_title
import io.github.samolego.canta.generated.resources.violet_sensor_guard_desc
import io.github.samolego.canta.generated.resources.violet_sensor_guard_title
import io.github.samolego.canta.generated.resources.violet_tools_lead
import io.github.samolego.canta.generated.resources.violet_tools_title
import io.github.samolego.canta.ui.component.ScreenTopBar
import org.jetbrains.compose.resources.stringResource

@Composable
fun VioletToolsScreen(
    onNavigateBack: () -> Unit,
    onOpenSelinux: () -> Unit,
    onOpenAndroidId: () -> Unit,
    onOpenDeviceSpoof: () -> Unit,
    onOpenSensorGuard: () -> Unit,
    onOpenPartitionManager: () -> Unit,
    onOpenModuleManager: () -> Unit,
) {
    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.violet_tools_title),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                VioletCard {
                    Text(
                        text = stringResource(Res.string.violet_tools_lead),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                VioletToolRow(
                    title = stringResource(Res.string.violet_selinux_title),
                    subtitle = stringResource(Res.string.violet_selinux_desc),
                    icon = Icons.Default.Security,
                    onClick = onOpenSelinux,
                )
            }
            item {
                VioletToolRow(
                    title = stringResource(Res.string.violet_sensor_guard_title),
                    subtitle = stringResource(Res.string.violet_sensor_guard_desc),
                    icon = Icons.Default.Sensors,
                    onClick = onOpenSensorGuard,
                )
            }
            item {
                VioletToolRow(
                    title = stringResource(Res.string.violet_android_id_title),
                    subtitle = stringResource(Res.string.violet_android_id_desc),
                    icon = Icons.Default.Fingerprint,
                    onClick = onOpenAndroidId,
                )
            }
            item {
                VioletToolRow(
                    title = stringResource(Res.string.violet_device_spoof_title),
                    subtitle = stringResource(Res.string.violet_device_spoof_desc),
                    icon = Icons.Default.Smartphone,
                    onClick = onOpenDeviceSpoof,
                )
            }
            item {
                VioletToolRow(
                    title = stringResource(Res.string.violet_partition_manager_title),
                    subtitle = stringResource(Res.string.violet_partition_manager_desc),
                    icon = Icons.Default.SdStorage,
                    onClick = onOpenPartitionManager,
                )
            }
            item {
                VioletToolRow(
                    title = stringResource(Res.string.violet_module_manager_title),
                    subtitle = stringResource(Res.string.violet_module_manager_desc),
                    icon = Icons.Default.Extension,
                    onClick = onOpenModuleManager,
                )
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}
