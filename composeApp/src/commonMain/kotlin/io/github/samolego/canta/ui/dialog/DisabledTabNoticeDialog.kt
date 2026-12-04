package io.github.samolego.canta.ui.dialog

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.samolego.canta.ui.component.CantaDialog
import kotlinx.coroutines.delay
import io.github.samolego.canta.generated.resources.dt_ok
import io.github.samolego.canta.generated.resources.dt_ok_wait
import io.github.samolego.canta.generated.resources.dt_title
import io.github.samolego.canta.generated.resources.dt_body
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.dt_body
import io.github.samolego.canta.generated.resources.dt_ok
import io.github.samolego.canta.generated.resources.dt_ok_wait
import io.github.samolego.canta.generated.resources.dt_title
import io.github.samolego.canta.generated.resources.Res

/** 「我知道了」要等这么久才可点，强迫用户把说明读完。 */
private const val COUNTDOWN_SECONDS = 5

/**
 * 第一次切到「已停用」那一页的说明：这一页默认只收**自己动手停的**应用；厂家出厂预设停用的
 * 不在这里，要看得去设置页打开「显示系统停用的应用」。按钮倒计时 [COUNTDOWN_SECONDS] 秒之后
 * 才可点，关掉之后由调用方落盘，以后不再弹。
 */
@Composable
fun DisabledTabNoticeDialog(onDismiss: () -> Unit) {
    var secondsLeft by remember { mutableIntStateOf(COUNTDOWN_SECONDS) }
    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft--
        }
    }
    CantaDialog(
        onDismissRequest = { if (secondsLeft == 0) onDismiss() },
        title = stringResource(Res.string.dt_title),
        dismissible = false,
        buttons = {
            TextButton(
                enabled = secondsLeft == 0,
                onClick = onDismiss,
            ) {
                Text(
                    if (secondsLeft == 0) {
                        stringResource(Res.string.dt_ok)
                    } else {
                        stringResource(Res.string.dt_ok_wait, secondsLeft)
                    },
                )
            }
        },
    ) {
        Text(
            text = stringResource(Res.string.dt_body),
        )
    }
}
