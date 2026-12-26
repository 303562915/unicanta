package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.airport_auth_cancel
import io.github.samolego.canta.generated.resources.airport_auth_save
import io.github.samolego.canta.generated.resources.airport_auth_verify
import io.github.samolego.canta.generated.resources.airport_auth_password_confirm
import io.github.samolego.canta.generated.resources.airport_auth_password_hint
import io.github.samolego.canta.generated.resources.airport_auth_password_invalid
import io.github.samolego.canta.generated.resources.airport_auth_password_label
import io.github.samolego.canta.generated.resources.airport_auth_password_mismatch
import io.github.samolego.canta.generated.resources.airport_auth_password_short
import io.github.samolego.canta.generated.resources.airport_auth_password_wrong
import io.github.samolego.canta.generated.resources.airport_auth_setup_title
import io.github.samolego.canta.generated.resources.airport_auth_title
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.lock.LaunchPassword
import org.jetbrains.compose.resources.stringResource

/** Local password setup and verification for the airport page. */
@Composable
fun AirportPasswordDialog(
    setup: Boolean,
    verifier: String = "",
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit,
    onPasswordSet: (String) -> Unit = {},
) {
    var password by remember(setup) { mutableStateOf("") }
    var confirmation by remember(setup) { mutableStateOf("") }
    var error by remember(setup) { mutableStateOf<String?>(null) }
    val title = stringResource(if (setup) Res.string.airport_auth_setup_title else Res.string.airport_auth_title)
    val passwordShort = stringResource(Res.string.airport_auth_password_short)
    val passwordMismatch = stringResource(Res.string.airport_auth_password_mismatch)
    val passwordInvalid = stringResource(Res.string.airport_auth_password_invalid)
    val passwordWrong = stringResource(Res.string.airport_auth_password_wrong)
    val cancelLabel = stringResource(Res.string.airport_auth_cancel)
    val actionLabel = stringResource(if (setup) Res.string.airport_auth_save else Res.string.airport_auth_verify)

    CantaDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            TextButton(onClick = onDismiss) { Text(cancelLabel) }
            TextButton(
                enabled = password.isNotEmpty() && (!setup || confirmation.isNotEmpty()),
                onClick = {
                    error = when {
                        setup && !LaunchPassword.isValid(password) -> passwordShort
                        setup && password != confirmation -> passwordMismatch
                        setup -> {
                            onPasswordSet(LaunchPassword.hash(password))
                            onDismiss()
                            null
                        }
                        !LaunchPassword.isValidVerifier(verifier) -> passwordInvalid
                        LaunchPassword.matches(password, verifier) -> {
                            onAuthenticated()
                            onDismiss()
                            null
                        }
                        else -> passwordWrong
                    }
                    password = ""
                    confirmation = ""
                },
            ) { Text(actionLabel) }
        },
    ) {
        if (setup) {
            Text(stringResource(Res.string.airport_auth_password_hint))
        }
        OutlinedTextField(
            value = password,
            onValueChange = { password = it.take(128); error = null },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
            label = { Text(stringResource(Res.string.airport_auth_password_label)) },
        )
        if (setup) {
            OutlinedTextField(
                value = confirmation,
                onValueChange = { confirmation = it.take(128); error = null },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(stringResource(Res.string.airport_auth_password_confirm)) },
            )
        }
        error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
    }
}
