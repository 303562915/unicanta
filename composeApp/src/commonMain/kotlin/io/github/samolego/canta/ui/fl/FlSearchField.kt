package io.github.samolego.canta.ui.fl

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.search
import org.jetbrains.compose.resources.stringResource

/**
 * 胶囊搜索框：FlClash 那条形的搜索栏——圆角胶囊、**无描边**、底色比页面高一层，
 * 空的时候显示一行占位字。
 *
 * 抽出来是因为「首页（应用列表）」的顶栏和「冻结池」用的必须是同一个东西：
 * 两边各写一份，迟早一边是胶囊、一边是 Material 的 `OutlinedTextField` 方框，
 * 同一个应用里出现两种搜索框，读起来就是没做完。
 *
 * 有意不用 `OutlinedTextField`：它的描边、浮动 label、内建的高度都跟这套外观打架，
 * 想改就得把颜色和形状逐项覆盖一遍，最后还不如直接用 `BasicTextField` 画一层底。
 *
 * @param placeholder 空值时的占位文字；null = 用通用的「搜索」。
 * @param focusRequester 传进来才会挂上焦点请求器（调用方用它来"点开就聚焦"）。
 * @param imeAction 软键盘上的动作键；搜索框就是 `Search`。
 */
@Composable
internal fun FlSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    focusRequester: FocusRequester? = null,
    imeAction: ImeAction = ImeAction.Search,
) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused) keyboard?.show()
    }
    // 底色取「页面之上那一层」：搜索框浮在内容上，不能和页面同色，否则只剩一圈看不见的边。
    val fill = FlSurfaceLevel.Page.raised.colorOf(scheme)
    val hint = placeholder ?: stringResource(Res.string.search)
    Box(
        modifier = modifier
            // 顺序是 clip → drawBehind → padding：底色画在文字下面，内边距再让文字离开边缘。
            .clip(RoundedCornerShape(percent = 50))
            .drawBehind { drawRect(fill) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 占位字用普通 Text 叠在输入框下面：BasicTextField 的 decorationBox 在这里没有必要，
        // 而且那个 API 一改就要重写整块。
        if (value.isEmpty()) {
            Text(
                text = hint,
                style = FlText.subheadline,
                color = scheme.onSurfaceVariant,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused },
            textStyle = LocalTextStyle.current.merge(FlText.subheadline.copy(color = scheme.onSurface)),
            singleLine = true,
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(onSearch = {}),
        )
    }
}
