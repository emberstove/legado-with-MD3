package io.legado.app.utils

import io.legado.app.constant.AppPattern

/**
 * 作者名归一化（去“作者：/著”前缀并去首尾空白）。
 * 纯 Kotlin，不依赖 Android，可被纯 JVM 单测直接引用。
 * 仅收敛原有“去前缀 + trim”口径的调用点；不改变未 trim 调用点的行为。
 */
fun String.cleanAuthorName(): String = replace(AppPattern.authorRegex, "").trim()
