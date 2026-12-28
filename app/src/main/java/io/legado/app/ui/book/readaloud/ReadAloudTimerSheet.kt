package io.legado.app.ui.book.readaloud

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.model.PlaybackTimer
import io.legado.app.domain.model.settings.ReadAloudTimerMode
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.modalBottomSheet.MochiSheetLayout
import io.legado.app.ui.widget.components.settingItem.TinyDropdownSettingItem
import io.legado.app.ui.widget.components.settingItem.TinySwitchSettingItem
import io.legado.app.ui.widget.components.tabRow.CardTabRow
import io.legado.app.ui.widget.components.text.AppText
import kotlin.math.roundToInt

/**
 * 朗读定时设置（宿主无关）。
 *
 * 经典控制面板与听书播放界面共用这一张表单，所以只接受原始值 + 回调，
 * 不依赖任一宿主的 UiState/Intent：两边各自把状态与意图映射进来，
 * 否则只能复制一份表单，两种定时模式互斥的规则迟早只在一边生效。
 */
data class ReadAloudTimerConfig(
    val mode: ReadAloudTimerMode,
    val minutes: Int,
    val chapters: Int,
    /** 分钟模式到点后是否读完本章再停；章节模式不需要它。 */
    val finishCurrentChapterAfterTimer: Boolean = false,
)

/** 定时拉条上限：常用区间 0..90 分钟，90 以上仍可通过数字输入或预设选择。 */
const val READ_ALOUD_TIMER_MINUTE_SLIDER_MAX = 90

@Composable
fun ReadAloudTimerSheet(
    show: Boolean,
    config: ReadAloudTimerConfig,
    onDismissRequest: () -> Unit,
    onSetMode: (ReadAloudTimerMode) -> Unit,
    onSetMinutes: (Int) -> Unit,
    onSetChapters: (Int) -> Unit,
    onSetFinishCurrentChapterAfterTimer: (Boolean) -> Unit,
) {
    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.set_timer),
        mochiLayout = MochiSheetLayout.Compact,
    ) {
        ReadAloudTimerForm(
            config = config,
            onSetMode = onSetMode,
            onSetMinutes = onSetMinutes,
            onSetChapters = onSetChapters,
            onSetFinishCurrentChapterAfterTimer = onSetFinishCurrentChapterAfterTimer,
            minuteSliderMax = READ_ALOUD_TIMER_MINUTE_SLIDER_MAX,
        )
    }
}

/**
 * 定时设置表单本体：既能装进弹层，也能直接内联到朗读控制面板，让拉条默认可见。
 *
 * [compact] 用于经典控制面板：省去独立的模式页签行与模式文字，点左侧图标即可在
 * 「按时间 / 按章节」之间切换（图标随模式变化并弹短提示），与语速行保持完全一致的
 * 图标尺寸、左列宽度和滑杆起止位置。
 */
@Composable
fun ReadAloudTimerForm(
    config: ReadAloudTimerConfig,
    onSetMode: (ReadAloudTimerMode) -> Unit,
    onSetMinutes: (Int) -> Unit,
    onSetChapters: (Int) -> Unit,
    onSetFinishCurrentChapterAfterTimer: (Boolean) -> Unit,
    minuteSliderMax: Int = READ_ALOUD_TIMER_MINUTE_SLIDER_MAX,
    initiallyExpanded: Boolean = true,
    showQuickPresets: Boolean = true,
    showFinishCurrentChapterSwitch: Boolean = true,
    compact: Boolean = false,
    inCard: Boolean = true,
) {
    var minutesPreview by remember(config.minutes) {
        mutableFloatStateOf(config.minutes.toFloat())
    }
    var chaptersPreview by remember(config.chapters) {
        mutableFloatStateOf(config.chapters.toFloat())
    }
    // valueFormat 不是 @Composable 上下文，用 context 取文案（stringResource 在此不可用）
    val context = LocalContext.current
    val closeLabel = stringResource(R.string.close)
    val resources = LocalResources.current
    val minuteLabel = stringResource(R.string.read_aloud_timer_by_minute)
    val chapterLabel = stringResource(R.string.read_aloud_timer_by_chapter)
    val modeSwitchLabel = stringResource(R.string.read_aloud_timer_mode)
    val currentModeLabel = if (config.mode == ReadAloudTimerMode.Chapter) chapterLabel else minuteLabel

    if (!compact) {
        // 两种定时互斥，切页签立即写入，不留「选了模式但没设值」的中间态
        CardTabRow(
            tabTitles = listOf(minuteLabel, chapterLabel),
            selectedTabIndex = if (config.mode == ReadAloudTimerMode.Chapter) 1 else 0,
            onTabSelected = { index ->
                onSetMode(
                    if (index == 1) ReadAloudTimerMode.Chapter else ReadAloudTimerMode.Minute
                )
            },
        )
        Spacer(modifier = Modifier.padding(top = 8.dp))
    }

    val leadingContent: @Composable () -> Unit = if (compact) {
        {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        role = Role.Button,
                        onClick = {
                            val nextMode = if (config.mode == ReadAloudTimerMode.Chapter) {
                                ReadAloudTimerMode.Minute
                            } else {
                                ReadAloudTimerMode.Chapter
                            }
                            onSetMode(nextMode)
                            Toast.makeText(
                                context,
                                if (nextMode == ReadAloudTimerMode.Chapter) chapterLabel else minuteLabel,
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(
                    imageVector = if (config.mode == ReadAloudTimerMode.Chapter) {
                        Icons.Default.FormatListNumbered
                    } else {
                        Icons.Default.AlarmAdd
                    },
                    contentDescription = "$modeSwitchLabel：$currentModeLabel",
                    tint = LegadoTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ReadAloudCompactIconSize),
                )
            }
        }
    } else {
        {
            AppIcon(
                imageVector = Icons.Default.AlarmAdd,
                contentDescription = modeSwitchLabel,
                tint = LegadoTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }

    if (config.mode == ReadAloudTimerMode.Chapter) {
        val chapterPresets = listOf(0, 1, 2, 3, 5, 8, 10, 15, 20)
        val chapterDisplayEntries = chapterPresets.map { ch ->
            if (ch == 0) closeLabel
            else resources.getString(R.string.timer_chapters, ch)
        }.toTypedArray()
        val chapterEntryValues = chapterPresets.map { it.toString() }.toTypedArray()
        val currentChapters = chaptersPreview.roundToInt()
        val currentChaptersDisplay = if (currentChapters == 0) closeLabel
        else resources.getString(R.string.timer_chapters, currentChapters)

        if (showQuickPresets) {
            TinyDropdownSettingItem(
                title = stringResource(R.string.timer_preset_duration),
                selectedValue = currentChapters.toString(),
                selectedDisplay = currentChaptersDisplay,
                displayEntries = chapterDisplayEntries,
                entryValues = chapterEntryValues,
                modifier = Modifier.padding(bottom = 4.dp),
                color = LegadoTheme.colorScheme.surfaceContainerHigh,
                onValueChange = { valueStr ->
                    val chapters = valueStr.toIntOrNull() ?: 0
                    chaptersPreview = chapters.toFloat()
                    onSetChapters(chapters)
                },
            )
        }
        ReadAloudCompactSliderRow(
            title = chapterLabel,
            value = chaptersPreview.coerceIn(0f, PlaybackTimer.MAX_CHAPTERS.toFloat()),
            valueRange = 0f..PlaybackTimer.MAX_CHAPTERS.toFloat(),
            // 一章一档；0 保留给「关闭」
            steps = PlaybackTimer.MAX_CHAPTERS - 1,
            leadingContent = leadingContent,
            inCard = inCard,
            inputRange = 0..PlaybackTimer.MAX_CHAPTERS,
            inputInitialValue = config.chapters,
            onValueInput = { chapters ->
                chaptersPreview = chapters.toFloat()
                onSetChapters(chapters)
            },
            valueLabel = { value ->
                if (value == 0f) closeLabel
                else resources.getString(R.string.timer_chapters, value.roundToInt())
            },
            // 拖动中只更新本地预览、松手才写设置：拖动中写会与外部 value 回流打架，滑块会跳
            onValueChange = { chaptersPreview = it },
            onValueChangeFinished = { onSetChapters(chaptersPreview.roundToInt()) },
        )
    } else {
        val minutePresets = listOf(0, 10, 15, 20, 25, 30, 45, 60, 90, 120, 180)
        val minuteDisplayEntries = minutePresets.map { min ->
            if (min == 0) closeLabel
            else resources.getString(R.string.timer_m, min)
        }.toTypedArray()
        val minuteEntryValues = minutePresets.map { it.toString() }.toTypedArray()
        val currentMinutes = minutesPreview.roundToInt()
        val currentMinutesDisplay = if (currentMinutes == 0) closeLabel
        else resources.getString(R.string.timer_m, currentMinutes)

        if (showQuickPresets) {
            TinyDropdownSettingItem(
                title = stringResource(R.string.timer_preset_duration),
                selectedValue = currentMinutes.toString(),
                selectedDisplay = currentMinutesDisplay,
                displayEntries = minuteDisplayEntries,
                entryValues = minuteEntryValues,
                modifier = Modifier.padding(bottom = 4.dp),
                color = LegadoTheme.colorScheme.surfaceContainerHigh,
                onValueChange = { valueStr ->
                    val minutes = valueStr.toIntOrNull() ?: 0
                    minutesPreview = minutes.toFloat()
                    onSetMinutes(minutes)
                },
            )
        }
        ReadAloudCompactSliderRow(
            title = minuteLabel,
            value = minutesPreview.coerceIn(0f, minuteSliderMax.toFloat()),
            valueRange = 0f..minuteSliderMax.toFloat(),
            // 一分钟一档；0 保留给「关闭」
            steps = minuteSliderMax - 1,
            leadingContent = leadingContent,
            inCard = inCard,
            inputRange = 0..PlaybackTimer.MAX_MINUTES,
            inputInitialValue = config.minutes,
            onValueInput = { minutes ->
                minutesPreview = minutes.toFloat()
                onSetMinutes(minutes)
            },
            valueLabel = { value ->
                val shown = if (value >= minuteSliderMax.toFloat() &&
                    minutesPreview.roundToInt() > minuteSliderMax
                ) {
                    minutesPreview.roundToInt().toFloat()
                } else {
                    value
                }
                if (shown == 0f) closeLabel
                else resources.getString(R.string.timer_m, shown.roundToInt())
            },
            onValueChange = { minutesPreview = it },
            onValueChangeFinished = { onSetMinutes(minutesPreview.roundToInt()) },
        )
        // 「读完本章再停」是分钟模式的修饰项：章节模式本身就是停在章末，这里不显示
        if (showFinishCurrentChapterSwitch) {
            TinySwitchSettingItem(
                title = stringResource(R.string.finish_current_chapter_after_timer),
                description = stringResource(R.string.finish_current_chapter_after_timer_summary),
                checked = config.finishCurrentChapterAfterTimer,
                modifier = Modifier.padding(vertical = 4.dp),
                color = LegadoTheme.colorScheme.surfaceContainerHigh,
                onCheckedChange = onSetFinishCurrentChapterAfterTimer,
            )
        }
    }
}
