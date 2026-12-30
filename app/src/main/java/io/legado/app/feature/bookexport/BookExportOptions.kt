package io.legado.app.feature.bookexport

import io.legado.app.domain.model.settings.BookExportSettings

val BookExportSettings.isCustomEpubExportEnabled: Boolean
    get() = enableCustomExport && exportType == 1

fun BookExportSettings.usesCustomEpubExport(isManga: Boolean): Boolean =
    !isManga && isCustomEpubExportEnabled

fun BookExportSettings.exportTypeFor(isManga: Boolean): String =
    if (isManga) mangaExportFormat.value else if (exportType == 1) "epub" else "txt"
