package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.airport_auth_cancel
import io.github.samolego.canta.generated.resources.airport_auth_method_biometric
import io.github.samolego.canta.generated.resources.airport_auth_method_biometric_desc
import io.github.samolego.canta.generated.resources.airport_auth_method_password
import io.github.samolego.canta.generated.resources.airport_auth_method_password_desc
import io.github.samolego.canta.generated.resources.airport_auth_method_title
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.lock.AirportAuthMethod
import org.jetbrains.compose.resources.stringResource

/** Lets the user choose between the phone's own unlock and an app-local password. */
@Composable
fun AirportAuthMethodDialog(
    current: AirportAuthMethod?,
    biometricAvailable: Boolean,
    onBiometric: () -> Unit,
    onPassword: () -> Unit,
    onDismiss: () -> Unit,
) {
    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.airport_auth_method_title),
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.airport_auth_cancel)) }
        },
    ) {
        if (biometricAvailable) {
            MethodRow(
                title = stringResource(Res.string.airport_auth_method_biometric),
                description = stringResource(Res.string.airport_auth_method_biometric_desc),
                selected = current == AirportAuthMethod.Biometric,
                onClick = onBiometric,
            )
            Spacer(Modifier.height(8.dp))
        }
        MethodRow(
            title = stringResource(Res.string.airport_auth_method_password),
            description = stringResource(Res.string.airport_auth_method_password_desc),
            selected = current == AirportAuthMethod.Password,
            onClick = onPassword,
        )
    }
}

@Composable
private fun MethodRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            FlGlyphIcon(
                glyph = FlGlyphs.check,
                size = 16.dp,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
