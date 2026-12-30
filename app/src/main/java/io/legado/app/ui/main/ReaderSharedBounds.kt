package io.legado.app.ui.main

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 阅读页与书架封面之间不做共享元素转场：打开阅读页直接满屏显示，
 * 返回书架只保留 nav3 的 240ms 交叉淡出，避免封面格与全屏之间的
 * 裁剪框缩放出现「中间小卡片」等不对称过渡。
 *
 * 保留函数签名以便调用点不变；sharedCoverKey 等参数当前不再参与转场。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.readerSharedBounds(
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedCoverKey: String?,
    displayCornerRadiusPx: Float,
    density: Float,
): Modifier = this
