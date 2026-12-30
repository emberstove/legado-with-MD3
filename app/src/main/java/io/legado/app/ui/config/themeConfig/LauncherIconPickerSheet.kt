package io.legado.app.ui.config.themeConfig

import android.content.ComponentName
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.legado.app.R
import io.legado.app.ui.main.Launcher0
import io.legado.app.ui.main.LauncherW
import io.legado.app.ui.main.LauncherA0
import io.legado.app.ui.main.LauncherA1
import io.legado.app.ui.main.LauncherA2
import io.legado.app.ui.main.LauncherA3
import io.legado.app.ui.main.LauncherA4
import io.legado.app.ui.main.LauncherA5
import io.legado.app.ui.main.LauncherA6
import io.legado.app.ui.main.LauncherA7
import io.legado.app.ui.main.LauncherA8
import io.legado.app.ui.main.LauncherA9
import io.legado.app.ui.main.LauncherA10
import io.legado.app.ui.main.LauncherA11
import io.legado.app.ui.main.LauncherA12
import io.legado.app.ui.main.LauncherA13
import io.legado.app.ui.main.LauncherA14
import io.legado.app.ui.main.LauncherA15
import io.legado.app.ui.main.LauncherA16
import io.legado.app.ui.main.LauncherA17
import io.legado.app.ui.main.LauncherA18
import io.legado.app.ui.main.LauncherA19
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.utils.getCompatDrawable
import splitties.init.appCtx

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LauncherIconPickerSheet(
    show: Boolean,
    selectedValue: String,
    onDismissRequest: () -> Unit,
    onValueChange: (String) -> Unit
) {
    val context = LocalContext.current
    val icons = LauncherIcons.list

    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.change_icon)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(icons, key = { it.value }) { item ->

                    val isSelected = item.value == selectedValue
                    val drawable = remember(item.resId) {
                        context.getCompatDrawable(item.resId)
                    }

                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.large)
                            .background(
                                if (isSelected)
                                    LegadoTheme.colorScheme.secondaryContainer
                                else
                                    LegadoTheme.colorScheme.surfaceContainer
                            )
                            .then(
                                if (isSelected) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = LegadoTheme.colorScheme.primary,
                                        shape = MaterialTheme.shapes.large
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable {
                                onValueChange(item.value)
                                onDismissRequest()
                            }
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                ImageView(ctx).apply {
                                    scaleType = ImageView.ScaleType.FIT_CENTER
                                }
                            },
                            update = { imageView ->
                                imageView.setImageDrawable(drawable)
                            },
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

data class LauncherIconItem(
    val value: String,
    val label: String,
    val resId: Int,
    val component: ComponentName
)

object LauncherIcons {

    val list = listOf(
        LauncherIconItem(
            value = "launcherw",
            label = "iconWhite",
            resId = R.mipmap.launcherw,
            component = ComponentName(appCtx, LauncherW::class.java)
        ),
        LauncherIconItem(
            value = "launcher0",
            label = "icon0",
            resId = R.mipmap.launcher0,
            component = ComponentName(appCtx, Launcher0::class.java)
        ),
        LauncherIconItem(
            value = "launcherA0",
            label = "iconA0",
            resId = R.mipmap.launchera0,
            component = ComponentName(appCtx, LauncherA0::class.java)
        ),
        LauncherIconItem(
            value = "launcherA1",
            label = "iconA1",
            resId = R.mipmap.launchera1,
            component = ComponentName(appCtx, LauncherA1::class.java)
        ),
        LauncherIconItem(
            value = "launcherA2",
            label = "iconA2",
            resId = R.mipmap.launchera2,
            component = ComponentName(appCtx, LauncherA2::class.java)
        ),
        LauncherIconItem(
            value = "launcherA3",
            label = "iconA3",
            resId = R.mipmap.launchera3,
            component = ComponentName(appCtx, LauncherA3::class.java)
        ),
        LauncherIconItem(
            value = "launcherA4",
            label = "iconA4",
            resId = R.mipmap.launchera4,
            component = ComponentName(appCtx, LauncherA4::class.java)
        ),
        LauncherIconItem(
            value = "launcherA5",
            label = "iconA5",
            resId = R.mipmap.launchera5,
            component = ComponentName(appCtx, LauncherA5::class.java)
        ),
        LauncherIconItem(
            value = "launcherA6",
            label = "iconA6",
            resId = R.mipmap.launchera6,
            component = ComponentName(appCtx, LauncherA6::class.java)
        ),
        LauncherIconItem(
            value = "launcherA7",
            label = "iconA7",
            resId = R.mipmap.launchera7,
            component = ComponentName(appCtx, LauncherA7::class.java)
        ),
        LauncherIconItem(
            value = "launcherA8",
            label = "iconA8",
            resId = R.mipmap.launchera8,
            component = ComponentName(appCtx, LauncherA8::class.java)
        ),
        LauncherIconItem(
            value = "launcherA9",
            label = "iconA9",
            resId = R.mipmap.launchera9,
            component = ComponentName(appCtx, LauncherA9::class.java)
        ),
        LauncherIconItem(
            value = "launcherA10",
            label = "iconA10",
            resId = R.mipmap.launchera10,
            component = ComponentName(appCtx, LauncherA10::class.java)
        ),
        LauncherIconItem(
            value = "launcherA11",
            label = "iconA11",
            resId = R.mipmap.launchera11,
            component = ComponentName(appCtx, LauncherA11::class.java)
        ),
        LauncherIconItem(
            value = "launcherA12",
            label = "iconA12",
            resId = R.mipmap.launchera12,
            component = ComponentName(appCtx, LauncherA12::class.java)
        ),
        LauncherIconItem(
            value = "launcherA13",
            label = "iconA13",
            resId = R.mipmap.launchera13,
            component = ComponentName(appCtx, LauncherA13::class.java)
        ),
        LauncherIconItem(
            value = "launcherA14",
            label = "iconA14",
            resId = R.mipmap.launchera14,
            component = ComponentName(appCtx, LauncherA14::class.java)
        ),
        LauncherIconItem(
            value = "launcherA15",
            label = "iconA15",
            resId = R.mipmap.launchera15,
            component = ComponentName(appCtx, LauncherA15::class.java)
        ),
        LauncherIconItem(
            value = "launcherA16",
            label = "iconA16",
            resId = R.mipmap.launchera16,
            component = ComponentName(appCtx, LauncherA16::class.java)
        ),
        LauncherIconItem(
            value = "launcherA17",
            label = "iconA17",
            resId = R.mipmap.launchera17,
            component = ComponentName(appCtx, LauncherA17::class.java)
        ),
        LauncherIconItem(
            value = "launcherA18",
            label = "iconA18",
            resId = R.mipmap.launchera18,
            component = ComponentName(appCtx, LauncherA18::class.java)
        ),
        LauncherIconItem(
            value = "launcherA19",
            label = "iconA19",
            resId = R.mipmap.launchera19,
            component = ComponentName(appCtx, LauncherA19::class.java)
        ),
    )

    fun find(value: String?): LauncherIconItem? {
        return list.find { it.value == value }
    }
}