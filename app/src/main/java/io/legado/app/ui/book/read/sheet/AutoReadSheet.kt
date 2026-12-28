package io.legado.app.ui.book.read.sheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.data.repository.ReadPreferences
import io.legado.app.data.repository.ReadSettingsRepository
import io.legado.app.feature.reader.core.transition.ReaderAutoPagePolicy
import io.legado.app.ui.book.read.ConfigUpdate
import io.legado.app.ui.book.read.ReadBookIntent
import io.legado.app.ui.book.readaloud.ReadAloudCompactSliderRow
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.text.AppText
import org.koin.compose.koinInject
import kotlin.math.roundToInt

private val AutoReadSpeedMin = ReaderAutoPagePolicy.MIN_SPEED_SECONDS
private val AutoReadSpeedMax = ReaderAutoPagePolicy.MAX_SPEED_SECONDS

@Composable
fun AutoReadSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    onIntent: (ReadBookIntent) -> Unit,
    onOpenChapterList: () -> Unit,
    onStopAutoPage: () -> Unit,
    onShowPageAnimConfig: () -> Unit,
) {
    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
    ) {
        AutoReadContent(
            onDismissRequest = onDismissRequest,
            onIntent = onIntent,
            onOpenChapterList = onOpenChapterList,
            onStopAutoPage = onStopAutoPage,
            onShowPageAnimConfig = onShowPageAnimConfig,
            modifier = Modifier
                .padding(bottom = 16.dp),
        )
    }
}

@Composable
fun AutoReadContent(
    onDismissRequest: () -> Unit,
    onIntent: (ReadBookIntent) -> Unit,
    onOpenChapterList: () -> Unit,
    onStopAutoPage: () -> Unit,
    onShowPageAnimConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val readSettingsRepository: ReadSettingsRepository = koinInject()
    val preferences by readSettingsRepository.preferences.collectAsStateWithLifecycle(
        initialValue = ReadPreferences()
    )
    val initialSpeed = remember {
        preferences.autoReadSpeed.coerceIn(AutoReadSpeedMin, AutoReadSpeedMax).toFloat()
    }
    var speed by remember { mutableFloatStateOf(initialSpeed) }

    LaunchedEffect(preferences.autoReadSpeed) {
        val clamped = preferences.autoReadSpeed.coerceIn(AutoReadSpeedMin, AutoReadSpeedMax)
        speed = clamped.toFloat()
        // 旧版本允许到 120s，进入本页时把超上限的历史值压回 90，避免显示与实际翻页间隔不一致
        if (preferences.autoReadSpeed != clamped) {
            onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.AutoReadSpeed(clamped)))
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        // 单行「图标 + 拉条 + 数值」，与朗读设置保持同一套紧凑滑杆观感
        ReadAloudCompactSliderRow(
            title = stringResource(R.string.auto_page_speed),
            icon = ImageVector.vectorResource(R.drawable.ic_auto_page),
            value = speed,
            valueRange = AutoReadSpeedMin.toFloat()..AutoReadSpeedMax.toFloat(),
            steps = AutoReadSpeedMax - AutoReadSpeedMin - 1,
            valueLabel = { "${it.roundToInt()}s" },
            onValueChange = {
                speed = it
                commitAutoReadSpeed(onIntent, it)
            },
            onValueChangeFinished = { commitAutoReadSpeed(onIntent, it) },
        )

        Spacer(Modifier.height(12.dp))

        // Action buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ActionButton(
                icon = R.drawable.ic_toc,
                label = stringResource(R.string.chapter_list),
                onClick = {
                    onDismissRequest()
                    onOpenChapterList()
                },
            )
            ActionButton(
                icon = R.drawable.ic_auto_page_stop,
                label = stringResource(R.string.stop),
                onClick = {
                    onStopAutoPage()
                    onDismissRequest()
                },
            )
            ActionButton(
                icon = R.drawable.ic_settings,
                label = stringResource(R.string.setting),
                onClick = {
                    onDismissRequest()
                    onShowPageAnimConfig()
                },
            )
        }
    }
}

private fun commitAutoReadSpeed(onIntent: (ReadBookIntent) -> Unit, value: Float) {
    val intSpeed = value.roundToInt().coerceIn(AutoReadSpeedMin, AutoReadSpeedMax)
    onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.AutoReadSpeed(intSpeed)))
}

@Composable
private fun ActionButton(
    icon: Int,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MediumTonalButton(
            onClick = onClick,
            icon = ImageVector.vectorResource(icon),
            contentDescription = label,
        )
        Spacer(Modifier.height(4.dp))
        AppText(
            text = label,
            style = LegadoTheme.typography.labelSmall,
        )
    }
}
