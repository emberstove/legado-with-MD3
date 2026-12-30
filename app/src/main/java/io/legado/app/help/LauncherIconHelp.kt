package io.legado.app.help

import android.content.ComponentName
import android.content.pm.PackageManager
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
import io.legado.app.ui.main.MainActivity
import splitties.init.appCtx

/**
 * Created by GKF on 2018/2/27.
 * 更换图标
 */
object LauncherIconHelp {
    private val packageManager: PackageManager = appCtx.packageManager
    private val mainActivity = ComponentName(appCtx, MainActivity::class.java.name)
    private val componentNames = arrayListOf(
        ComponentName(appCtx, LauncherW::class.java.name),
        ComponentName(appCtx, Launcher0::class.java.name),
        ComponentName(appCtx, LauncherA0::class.java.name),
        ComponentName(appCtx, LauncherA1::class.java.name),
        ComponentName(appCtx, LauncherA2::class.java.name),
        ComponentName(appCtx, LauncherA3::class.java.name),
        ComponentName(appCtx, LauncherA4::class.java.name),
        ComponentName(appCtx, LauncherA5::class.java.name),
        ComponentName(appCtx, LauncherA6::class.java.name),
        ComponentName(appCtx, LauncherA7::class.java.name),
        ComponentName(appCtx, LauncherA8::class.java.name),
        ComponentName(appCtx, LauncherA9::class.java.name),
        ComponentName(appCtx, LauncherA10::class.java.name),
        ComponentName(appCtx, LauncherA11::class.java.name),
        ComponentName(appCtx, LauncherA12::class.java.name),
        ComponentName(appCtx, LauncherA13::class.java.name),
        ComponentName(appCtx, LauncherA14::class.java.name),
        ComponentName(appCtx, LauncherA15::class.java.name),
        ComponentName(appCtx, LauncherA16::class.java.name),
        ComponentName(appCtx, LauncherA17::class.java.name),
        ComponentName(appCtx, LauncherA18::class.java.name),
        ComponentName(appCtx, LauncherA19::class.java.name)
    )

    @Volatile
    private var cachedEnabled: ComponentName? = null

    fun changeIcon(icon: String?) {
        if (icon.isNullOrEmpty()) return
        val target = componentNames.firstOrNull {
            icon.equals(it.className.substringAfterLast("."), true)
        }
        // 命中缓存时只做一次只读校验；冷启动、恢复配置或外部改动后回退只读遍历校准，
        // 避免遗留多个启用入口导致桌面双图标。只读查询不触发包重解析。
        val enabledComponents = cachedEnabled?.takeIf { isEnabled(it) }?.let { listOf(it) }
            ?: componentNames.filter { isEnabled(it) }
        enabledComponents.forEach {
            if (it != target) setEnabled(it, false)
        }
        if (target != null) {
            setEnabled(target, true)
            setEnabled(mainActivity, false)
        } else {
            setEnabled(mainActivity, true)
        }
        cachedEnabled = target
    }

    private fun isEnabled(component: ComponentName): Boolean =
        packageManager.getComponentEnabledSetting(component) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun setEnabled(component: ComponentName, enabled: Boolean) {
        val desired = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        if (packageManager.getComponentEnabledSetting(component) == desired) return
        packageManager.setComponentEnabledSetting(component, desired, PackageManager.DONT_KILL_APP)
    }

}
