package io.legado.app.ui.widget.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEach
import io.legado.app.R
import kotlinx.coroutines.withTimeout
import sh.calvin.reorderable.DragGestureDetector
import sh.calvin.reorderable.ReorderableCollectionItemScope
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

/**
 * 长按等待期间消费移动，不让父级 LazyColumn 跟着滚；按住稳住约半秒后开始拖动排序。
 *
 * 库自带的 longPressDraggableHandle 用 detectDragGesturesAfterLongPress，
 * 只要移动事件被消费就判为长按取消，因此不能在外层再挂滚动锁；
 * 这里改用自定义手势，把「锁滚动」和「长按判定」合在同一套手势里。
 */
fun Modifier.stableLongPressDraggableHandle(
    scope: ReorderableCollectionItemScope,
): Modifier = with(scope) {
    Modifier.draggableHandle(dragGestureDetector = LongPressWithoutParentScroll)
}

private object LongPressWithoutParentScroll : DragGestureDetector {
    override suspend fun PointerInputScope.detect(
        onDragStart: (Offset) -> Unit,
        onDragEnd: () -> Unit,
        onDragCancel: () -> Unit,
        onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit,
    ) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!waitForLongPressWithoutScroll(down)) return@awaitEachGesture
            onDragStart(down.position)
            val completed = drag(down.id) { change ->
                onDrag(change, change.positionChange())
                change.consume()
            }
            if (completed) {
                currentEvent.changes.fastForEach { if (it.changedToUp()) it.consume() }
                onDragEnd()
            } else {
                onDragCancel()
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.waitForLongPressWithoutScroll(
    down: PointerInputChange,
): Boolean {
    val timeout = viewConfiguration.longPressTimeoutMillis
    val touchSlop = viewConfiguration.touchSlop
    var cancelled = false
    try {
        withTimeout(timeout) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.fastFirstOrNull { it.id == down.id }
                if (change == null || !change.pressed ||
                    (change.position - down.position).getDistance() > touchSlop
                ) {
                    cancelled = true
                    break
                }
                // 长按等待期消费掉小幅移动，父级列表不会滚动，也不会触发强制滚回
                change.consume()
            }
        }
    } catch (_: PointerEventTimeoutCancellationException) {
        // 超时即长按成立，与系统 detectDragGesturesAfterLongPress 口径一致
    }
    return !cancelled
}
