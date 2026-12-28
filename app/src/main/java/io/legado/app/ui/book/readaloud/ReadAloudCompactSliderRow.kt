package io.legado.app.ui.book.readaloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppSlider
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.card.CompactCardCornerRadius
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.settingItem.LocalSliderDragState
import io.legado.app.ui.widget.components.text.AppText
import kotlin.math.roundToInt

/**
 * 朗读设置紧凑滑杆行：**左图标 + 中滑杆 + 右数值** 单行布局。
 *
 * 用来替代「标题行 + 展开滑杆行」的两行卡片（[io.legado.app.ui.widget.components.settingItem.TinySliderSettingItem]），
 * 语速、定时这类高频调节项各占一行即可，避免朗读控制面板过高。
 * 点击右侧数值可弹出自由输入框（[inputRange] 非空时）。
 */
@Composable
fun ReadAloudCompactSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: (Float) -> String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    /** 替代 [icon] 的自定义左侧区域，例如可点击切换定时方式的「图标 + 模式文字」。 */
    leadingContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    inputRange: IntRange? = null,
    inputInitialValue: Int = value.roundToInt(),
    onValueInput: ((Int) -> Unit)? = null,
) {
    var sliderValue by remember(value) { mutableFloatStateOf(value.coerceIn(valueRange)) }
    var isDragging by remember { mutableStateOf(false) }
    var showInputDialog by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    val dragState = LocalSliderDragState.current
    val alpha = if (enabled) 1f else 0.5f

    LaunchedEffect(value) {
        // 外部值回流时跳过拖动中，避免滑块回跳
        if (!isDragging) sliderValue = value.coerceIn(valueRange)
    }

    NormalCard(
        modifier = modifier
            .padding(bottom = 4.dp)
            .fillMaxWidth(),
        cornerRadius = CompactCardCornerRadius,
        containerColor = LegadoTheme.colorScheme.surfaceContainerLow.copy(alpha = alpha),
        contentColor = LegadoTheme.colorScheme.onSurface.copy(alpha = alpha),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else if (icon != null) {
                AppIcon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.width(12.dp))

            AppSlider(
                value = sliderValue,
                onValueChange = {
                    isDragging = true
                    sliderValue = it
                    onValueChange(it)
                    dragState?.startDragging()
                },
                onValueChangeFinished = {
                    isDragging = false
                    dragState?.stopDragging()
                    onValueChangeFinished()
                },
                valueRange = valueRange,
                steps = steps,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                accessibilityLabel = title,
                accessibilityValue = valueLabel(sliderValue),
            )
            Spacer(Modifier.width(12.dp))

            val labelText = valueLabel(sliderValue)
            Box(
                modifier = Modifier
                    .widthIn(min = 76.dp)
                    .then(
                        if (inputRange != null && onValueInput != null) {
                            Modifier.clickable(
                                enabled = enabled,
                                role = Role.Button,
                                onClick = {
                                    inputText = inputInitialValue.toString()
                                    showInputDialog = true
                                },
                            )
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.CenterEnd,
            ) {
                AppText(
                    text = labelText,
                    style = LegadoTheme.typography.titleMediumEmphasized,
                    color = LegadoTheme.colorScheme.onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
            }
        }
    }

    if (showInputDialog && inputRange != null && onValueInput != null) {
        AppAlertDialog(
            show = true,
            onDismissRequest = { showInputDialog = false },
            title = title,
            content = {
                AppTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = title,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmText = stringResource(R.string.ok),
            confirmEnabled = inputText.toIntOrNull()?.let { it in inputRange } == true,
            onConfirm = {
                inputText.toIntOrNull()?.let { parsed ->
                    if (parsed in inputRange) {
                        onValueInput(parsed)
                        showInputDialog = false
                    }
                }
            },
            dismissText = stringResource(R.string.cancel),
            onDismiss = { showInputDialog = false },
        )
    }
}
