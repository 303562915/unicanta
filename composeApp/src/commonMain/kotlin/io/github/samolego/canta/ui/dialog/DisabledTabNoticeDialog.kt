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

/** 「我知道了」要等这么久才可点，强迫用户把说明读完。 */
private const val COUNTDOWN_SECONDS = 5

/**
 * 第一次切到「已停用」那一页的说明：那一格里的应用多半是厂家出厂预设停用的，不是用户自己的
 * 决定，所以不用管；其中恢复不了的也一样。按钮倒计时 [COUNTDOWN_SECONDS] 秒之后才可点，
 * 关掉之后由调用方落盘，以后不再弹。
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
        title = "关于「已停用」应用",
        dismissible = false,
        buttons = {
            TextButton(
                enabled = secondsLeft == 0,
                onClick = onDismiss,
            ) {
                Text(if (secondsLeft == 0) "我知道了" else "我知道了（${secondsLeft}s）")
            }
        },
    ) {
        Text(
            "如果不是你主动停用的，就是厂家出厂预设停用的，属系统正常状态，不用管；" +
                "恢复不了的也一样，不用纠结。",
        )
    }
}
