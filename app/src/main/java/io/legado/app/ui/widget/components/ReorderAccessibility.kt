package io.legado.app.ui.widget.components

import androidx.compose.animation.core.tween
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
import sh.calvin.reorderable.ReorderableCollectionItemScope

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
 * 拖拽排序换位时使用的快速无回弹位移动画：只补间位置，不做淡入淡出。
 * 用短时 tween 而非弹簧，连续快速换位时条目立即让位，不会拖着手指慢慢追。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LazyItemScope.stableReorderItemAnimation(): Modifier = Modifier.animateItem(
    fadeInSpec = null,
    placementSpec = tween(durationMillis = 100),
    fadeOutSpec = null,
)

/**
 * 长按拖动排序手柄。
 *
 * 使用库自带的 longPressDraggableHandle：长按成立后由库消费移动事件，
 * 父级 LazyColumn 不会跟着滚；自定义 DragGestureDetector 若在 Initial 阶段
 * 提前消费事件会破坏拖动位移，导致卡片浮起却不跟手，故不再自造手势。
 */
fun Modifier.stableLongPressDraggableHandle(
    scope: ReorderableCollectionItemScope,
): Modifier = with(scope) {
    Modifier.longPressDraggableHandle()
}
