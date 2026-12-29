package io.legado.app.ui.widget.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.legado.app.R
import ui.feice.mochi.list.MochiLazyItemDefaults

@Composable
fun Modifier.reorderAccessibility(
    index: Int,
    itemCount: Int,
    enabled: Boolean = true,
    description: String? = null,
    onMove: (from: Int, to: Int) -> Unit,
): Modifier {
    if (!enabled || itemCount < 2 || index !in 0 until itemCount) return this

    val moveUpLabel = stringResource(R.string.a11y_move_up)
    val moveDownLabel = stringResource(R.string.a11y_move_down)
    val positionLabel = stringResource(R.string.a11y_reorder_position, index + 1, itemCount)
    return semantics {
        description?.let { contentDescription = it }
        // Follow the applied order rather than announcing a requested move before it commits.
        stateDescription = positionLabel
        customActions = buildList {
            if (index > 0) {
                add(CustomAccessibilityAction(moveUpLabel) {
                    onMove(index, index - 1)
                    true
                })
            }
            if (index < itemCount - 1) {
                add(CustomAccessibilityAction(moveDownLabel) {
                    onMove(index, index + 1)
                    true
                })
            }
        }
    }
}

/**
 * 拖拽排序换位时使用的无回弹位移动画：只补间位置，不做淡入淡出，
 * 避免连续换位时多条带回弹的弹簧叠加导致条目来回弹跳。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LazyItemScope.stableReorderItemAnimation(): Modifier = Modifier.animateItem(
    fadeInSpec = null,
    placementSpec = MochiLazyItemDefaults.Placement,
    fadeOutSpec = null,
)
