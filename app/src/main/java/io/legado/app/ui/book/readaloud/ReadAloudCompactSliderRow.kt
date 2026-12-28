package io.legado.app.ui.book.readaloud

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.card.CompactCardCornerRadius
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.text.AppText
import kotlin.math.roundToInt

/** 紧凑滑杆行左侧图标列宽度：同组内所有行用同一宽度，保证 logo 与滑杆起点严格对齐。 */
val ReadAloudCompactLeadingWidth: Dp = 32.dp

/** 紧凑滑杆行左侧图标尺寸：定时与语速使用同一尺寸。 */
val ReadAloudCompactIconSize: Dp = 24.dp

/** 紧凑滑杆行右侧数值列宽度：同组内所有行用同一宽度，保证滑杆终点严格对齐。 */
val ReadAloudCompactValueWidth: Dp = 60.dp

/** 行内水平留白与图标/滑杆/数值间距：尽量收紧，让两条滑杆更长。 */
private val ReadAloudCompactRowPadding: Dp = 8.dp
private val ReadAloudCompactItemGap: Dp = 8.dp

/** 自绘滑杆的细轨道厚度与短细拇指尺寸（替代引擎默认的粗竖条拇指 + 点状刻度）。 */
private val ReadAloudCompactTrackHeight: Dp = 4.dp
private val ReadAloudCompactThumbWidth: Dp = 3.dp
private val ReadAloudCompactThumbHeight: Dp = 16.dp
private val ReadAloudCompactTouchHeight: Dp = 40.dp

/**
 * 朗读设置紧凑滑杆行：**左图标 + 中滑杆 + 右数值** 单行布局。
 *
 * 用来替代「标题行 + 展开滑杆行」的两行卡片（[io.legado.app.ui.widget.components.settingItem.TinySliderSettingItem]），
 * 语速、定时这类高频调节项各占一行即可，避免朗读控制面板过高。
 * 点击右侧数值可弹出自由输入框（[inputRange] 非空时）。
 *
 * [inCard] 为 false 时由调用方把多行装进同一张卡片，仅渲染行内容；
 * [showTopDivider] 用于同卡片内第二行之后的分隔线。
 * 本组件不参与阅读菜单的「拖动滑杆降低面板透明度」联动：语速/定时调节不需要透过面板预览正文，
 * 否则拖动时整个朗读控制面板会骤然变透明。
 */
@Composable
fun ReadAloudCompactSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: (Float) -> String,
    onValueChange: (Float) -> Unit,
    /** 松手/无障碍提交时回调最终值，调用方无需再维护一份外部预览状态。 */
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    /** 替代 [icon] 的自定义左侧区域，例如可点击切换定时方式的图标按钮。 */
    leadingContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    inputRange: IntRange? = null,
    inputInitialValue: Int = value.roundToInt(),
    onValueInput: ((Int) -> Unit)? = null,
    inCard: Boolean = true,
    showTopDivider: Boolean = false,
) {
    // 记住键用 valueRange 而非 value：外部值回流统一走下面的 LaunchedEffect，
    // 否则拖动中实时写回设置会直接重建 sliderValue，绕过 !isDragging 防回跳保护。
    var sliderValue by remember(valueRange) { mutableFloatStateOf(value.coerceIn(valueRange)) }
    var isDragging by remember { mutableStateOf(false) }
    var showInputDialog by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    val alpha = if (enabled) 1f else 0.5f

    LaunchedEffect(value) {
        // 外部值回流时跳过拖动中，避免滑块回跳
        if (!isDragging) sliderValue = value.coerceIn(valueRange)
    }

    val rowContent: @Composable () -> Unit = {
        if (!inCard && showTopDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = ReadAloudCompactRowPadding),
                thickness = 0.75.dp,
                color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = ReadAloudCompactRowPadding, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier.width(ReadAloudCompactLeadingWidth),
                contentAlignment = Alignment.Center,
            ) {
                if (leadingContent != null) {
                    leadingContent()
                } else if (icon != null) {
                    AppIcon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                        modifier = Modifier.size(ReadAloudCompactIconSize),
                    )
                }
            }
            Spacer(Modifier.width(ReadAloudCompactItemGap))

            ReadAloudCompactSlider(
                value = sliderValue,
                valueRange = valueRange,
                steps = steps,
                enabled = enabled,
                label = title,
                stateText = valueLabel(sliderValue),
                onValueChange = {
                    isDragging = true
                    sliderValue = it
                    onValueChange(it)
                },
                onValueChangeFinished = {
                    isDragging = false
                    onValueChangeFinished(sliderValue)
                },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(ReadAloudCompactItemGap))

            val labelText = valueLabel(sliderValue)
            Box(
                modifier = Modifier
                    .width(ReadAloudCompactValueWidth)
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
                    style = LegadoTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
                    color = LegadoTheme.colorScheme.onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
            }
        }
    }

    if (inCard) {
        NormalCard(
            modifier = modifier
                .padding(bottom = 4.dp)
                .fillMaxWidth(),
            cornerRadius = CompactCardCornerRadius,
            containerColor = LegadoTheme.colorScheme.surfaceContainerLow.copy(alpha = alpha),
            contentColor = LegadoTheme.colorScheme.onSurface.copy(alpha = alpha),
        ) {
            rowContent()
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            rowContent()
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

/**
 * 朗读紧凑滑杆：细轨道 + 短细竖条拇指（3dp × 16dp），自带点击定位与拖动，
 * 不依赖当前 Compose 引擎的 Slider 样式，避免各引擎粗拇指/刻度点观感不一致。
 */
@Composable
private fun ReadAloudCompactSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    label: String,
    stateText: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span <= 0f) 0f else ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinish by rememberUpdatedState(onValueChangeFinished)
    val alpha = if (enabled) 1f else 0.5f
    val trackColor = LegadoTheme.colorScheme.primary.copy(alpha = 0.25f * alpha)
    val activeColor = LegadoTheme.colorScheme.primary.copy(alpha = alpha)

    fun snapFraction(target: Float): Float {
        val clamped = target.coerceIn(0f, 1f)
        // Material3 的 steps 表示「档数 - 1」，因此实际档数是 steps + 1
        val intervals = steps + 1
        return if (intervals <= 1) clamped else (clamped * intervals).roundToInt() / intervals.toFloat()
    }

    fun valueAtFraction(target: Float): Float =
        valueRange.start + snapFraction(target) * span

    BoxWithConstraints(
        modifier = modifier
            .height(ReadAloudCompactTouchHeight)
            .semantics {
                contentDescription = label
                stateDescription = stateText
                if (enabled) {
                    setProgress { target ->
                        val next = valueAtFraction(target)
                        if (next != currentValue) currentOnChange(next)
                        currentOnFinish()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .pointerInput(valueRange, steps, enabled) {
                val thumbWidthPx = ReadAloudCompactThumbWidth.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!enabled) return@awaitEachGesture
                    fun emitAt(x: Float) {
                        val usable = (size.width - thumbWidthPx).coerceAtLeast(1f)
                        val next = valueAtFraction((x - thumbWidthPx / 2f) / usable)
                        if (next != currentValue) currentOnChange(next)
                    }
                    emitAt(down.position.x)
                    // 只跟踪当前主指针：多指时第二指不该抢走滑杆，
                    // 主指抬起而仍有其它手指按下时平滑接管，避免手势悬空到全部抬起才回调。
                    var activePointerId = down.id
                    do {
                        val event = awaitPointerEvent()
                        var change = event.changes.firstOrNull { it.id == activePointerId }
                        if (change == null || !change.pressed) {
                            change = event.changes.firstOrNull { it.pressed } ?: break
                            activePointerId = change.id
                        }
                        emitAt(change.position.x)
                    } while (event.changes.any { it.pressed })
                    currentOnFinish()
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ReadAloudCompactTrackHeight)
                .clip(RoundedCornerShape(ReadAloudCompactTrackHeight / 2))
                .background(trackColor),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(ReadAloudCompactTrackHeight / 2))
                    .background(activeColor),
            )
        }
        val thumbTravel = maxWidth - ReadAloudCompactThumbWidth
        Box(
            modifier = Modifier
                .offset(x = thumbTravel * fraction)
                .width(ReadAloudCompactThumbWidth)
                .height(ReadAloudCompactThumbHeight)
                .clip(RoundedCornerShape(ReadAloudCompactThumbWidth / 2))
                .background(activeColor),
        )
    }
}
