package io.legado.app.ui.book.read.sheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.model.settings.ReadAloudTimerMode
import io.legado.app.domain.model.readaloud.ReadAloudSpeedLimit
import io.legado.app.ui.book.readaloud.ReadAloudCompactSliderRow
import io.legado.app.ui.book.readaloud.ReadAloudTimerConfig
import io.legado.app.ui.book.readaloud.ReadAloudTimerForm
import io.legado.app.ui.book.read.ReadBookIntent
import io.legado.app.ui.book.read.ReadBookUiState
import io.legado.app.ui.book.readaloud.player.formatReadAloudSpeedLabel
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.card.CompactCardCornerRadius
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.text.AppText
import kotlin.math.roundToInt

/**
 * 经典朗读控制面板的内容。
 *
 * 它自身不是弹层：宿主提供层级与动画。阅读界面用 `AppModalBottomSheet` 承载
 * （保留自下而上的进出动画与下拉关闭手势），因此不会再被塞进阅读菜单的一页里。
 */
@Composable
fun ReadAloudContent(
    state: ReadBookUiState,
    onIntent: (ReadBookIntent) -> Unit,
    onDismissRequest: () -> Unit,
    onOpenChapterList: () -> Unit,
    onGoToBackground: () -> Unit,
    onOpenMainMenu: () -> Unit,
    onShowReadAloudConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ttsSpeechRate = state.readAloudTtsSpeechRate
    val speedMax = ReadAloudSpeedLimit.sliderMax(state.readAloudMaxPlaybackSpeed)
    val speedSliderMax = minOf(ReadAloudSpeedLimit.SLIDER_MAX, speedMax)
    val speedValue = ttsSpeechRate.coerceIn(0, speedMax)
    var speechRatePreview by remember(speedValue, speedSliderMax) {
        mutableFloatStateOf(speedValue.coerceAtMost(speedSliderMax).toFloat())
    }

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        // Media controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediumTonalButton(
                onClick = { onIntent(ReadBookIntent.ReadAloudPrevParagraph) },
                icon = Icons.Default.SkipPrevious,
                contentDescription = stringResource(R.string.prev_sentence),
            )
            Spacer(Modifier.width(6.dp))
            MediumTonalButton(
                onClick = { onIntent(ReadBookIntent.ReadAloudTogglePause) },
                icon = if (state.isReadAloudPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                contentDescription = stringResource(
                    if (state.isReadAloudPaused) R.string.audio_play else R.string.pause
                ),
            )
            Spacer(Modifier.width(6.dp))
            MediumTonalButton(
                onClick = {
                    onIntent(ReadBookIntent.ReadAloudStop)
                    onDismissRequest()
                },
                icon = Icons.Default.Stop,
                contentDescription = stringResource(R.string.stop),
            )
            Spacer(Modifier.width(6.dp))
            MediumTonalButton(
                onClick = { onIntent(ReadBookIntent.ReadAloudNextParagraph) },
                icon = Icons.Default.SkipNext,
                text = stringResource(R.string.next_sentence),
            )
        }

        Spacer(Modifier.height(8.dp))

        // 定时与语速放在同一张白板内：固定左列/数值列宽度，保证两行 logo 大小一致、
        // 滑杆起止严格对齐；拖动时不触发阅读菜单的降透明度联动。
        // 定时分钟上限 90，90 以上仍可点右侧数值自由输入；两种定时模式互斥，
        // 点左侧图标切换并立即写入。
        NormalCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = CompactCardCornerRadius,
            containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
            contentColor = LegadoTheme.colorScheme.onSurface,
        ) {
            ReadAloudTimerForm(
                config = ReadAloudTimerConfig(
                    mode = ReadAloudTimerMode.fromStorage(state.readAloudTimerMode),
                    minutes = state.readAloudTtsTimer,
                    chapters = state.readAloudTimerChapters,
                    finishCurrentChapterAfterTimer = state.readAloudFinishCurrentChapterAfterTimer,
                ),
                onSetMode = { onIntent(ReadBookIntent.SetReadAloudTimerMode(it.storageValue)) },
                onSetMinutes = { onIntent(ReadBookIntent.SetReadAloudTtsTimer(it)) },
                onSetChapters = { onIntent(ReadBookIntent.SetReadAloudTimerChapters(it)) },
                onSetFinishCurrentChapterAfterTimer = {},
                // 快捷预设与「定时到点后读完本章」已移到「朗读设置」设置面板
                showQuickPresets = false,
                showFinishCurrentChapterSwitch = false,
                compact = true,
                inCard = false,
            )

            // 背景音乐总音量、跟随系统、多角色/配乐等一次性设定统一收进「朗读设置」面板；
            // 这里只留播放中随时要调的定时与语速，避免控制面板堆一排开关。
            ReadAloudCompactSliderRow(
                title = stringResource(R.string.read_aloud_speed),
                icon = Icons.Default.Speed,
                value = speedValue.coerceAtMost(speedSliderMax).toFloat(),
                valueRange = 0f..speedSliderMax.toFloat(),
                steps = (speedSliderMax - 1).coerceAtLeast(0),
                enabled = !state.readAloudTtsFollowSys,
                inputRange = 0..speedMax,
                inputInitialValue = speedValue,
                onValueInput = { onIntent(ReadBookIntent.SetReadAloudTtsSpeechRate(it)) },
                // 输入超过滑杆上限时，数值仍显示真实倍率，滑块停在右端
                valueLabel = { value ->
                    val effective = if (value >= speedSliderMax.toFloat() &&
                        speedValue > speedSliderMax
                    ) {
                        speedValue
                    } else {
                        value.roundToInt()
                    }
                    "${formatReadAloudSpeedLabel(effective)}x"
                },
                // 拖动中写设置会与外部 value 回流打架（滑块来回跳），松手才提交
                onValueChange = { speechRatePreview = it },
                onValueChangeFinished = {
                    onIntent(
                        ReadBookIntent.SetReadAloudTtsSpeechRate(
                            speechRatePreview.toInt().coerceAtMost(speedSliderMax)
                        )
                    )
                },
                inCard = false,
                showTopDivider = true,
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ActionButton(
                icon = Icons.Default.Menu,
                label = stringResource(R.string.main_menu),
                onClick = onOpenMainMenu,
            )
            ActionButton(
                icon = Icons.AutoMirrored.Filled.List,
                label = stringResource(R.string.chapter_list),
                onClick = onOpenChapterList,
            )
            ActionButton(
                icon = Icons.Default.VisibilityOff,
                label = stringResource(R.string.to_backstage),
                onClick = onGoToBackground,
            )
            ActionButton(
                icon = Icons.Default.Settings,
                label = stringResource(R.string.setting),
                onClick = onShowReadAloudConfig,
            )
            ActionButton(
                icon = Icons.Default.Headphones,
                label = stringResource(R.string.switch_to_read_aloud_player),
                onClick = { onIntent(ReadBookIntent.OpenReadAloudPlayer) },
            )
        }
    }
}

@Composable
private fun ActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MediumTonalButton(
            onClick = onClick,
            icon = icon,
            contentDescription = label,
        )
        Spacer(Modifier.height(4.dp))
        AppText(
            text = label,
            style = LegadoTheme.typography.labelSmall,
            // 下方文字与按钮的 contentDescription 重复，清掉语义只留按钮一个焦点，
            // 避免“设置/后台”这类入口被朗读两遍。
            modifier = Modifier.clearAndSetSemantics { },
            // 底栏有五个入口，标签在窄屏上会换行；单行 + 省略号保证按钮行高一致
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
