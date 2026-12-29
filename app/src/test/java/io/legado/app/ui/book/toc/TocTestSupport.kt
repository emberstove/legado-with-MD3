package io.legado.app.ui.book.toc

import io.legado.app.data.AppDatabase
import io.legado.app.data.repository.BookDomainRepositoryImpl
import io.legado.app.data.repository.BookRepository
import io.legado.app.data.repository.BookSourceRepository
import io.legado.app.data.repository.LocalBookRepository
import io.legado.app.domain.gateway.BookExportSettingsGateway
import io.legado.app.domain.gateway.BookSourceCallbackGateway
import io.legado.app.domain.gateway.DownloadCacheSettingsGateway
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.domain.model.settings.BookExportSettings
import io.legado.app.domain.model.settings.DownloadCacheSettings
import io.legado.app.domain.usecase.ConvertOnlineBookToLocalUseCase
import io.legado.app.domain.usecase.DeleteBooksUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** 构造 TocViewModel 所需的转换用例；这些测试不触发转本地，仅需满足构造签名。 */
internal fun createConvertOnlineBookToLocalUseCase(
    db: AppDatabase,
    bookRepository: BookRepository,
    bookSourceRepository: BookSourceRepository,
    otherSettingsGateway: OtherSettingsGateway,
): ConvertOnlineBookToLocalUseCase {
    val deleteBooksUseCase = DeleteBooksUseCase(
        bookRepository = BookDomainRepositoryImpl(
            db.bookDao,
            db.bookChapterDao,
            db.bookSeriesDao,
        ),
        localBookGateway = LocalBookRepository(db.bookDao),
        bookSourceCallbackGateway = object : BookSourceCallbackGateway {
            override suspend fun onDeleteFromShelf(bookUrl: String) = Unit
        },
    )
    val bookExportSettingsGateway = object : BookExportSettingsGateway {
        private val state = MutableStateFlow(BookExportSettings())
        override val currentSettings get() = state.value
        override val settings: Flow<BookExportSettings> = state
        override suspend fun update(transform: (BookExportSettings) -> BookExportSettings) {
            state.value = transform(state.value)
        }
    }
    val downloadCacheSettingsGateway = object : DownloadCacheSettingsGateway {
        private val state = MutableStateFlow(DownloadCacheSettings())
        override val currentSettings get() = state.value
        override val settings: Flow<DownloadCacheSettings> = state
        override suspend fun update(
            transform: (DownloadCacheSettings) -> DownloadCacheSettings,
        ) {
            state.value = transform(state.value)
        }
    }
    return ConvertOnlineBookToLocalUseCase(
        bookRepository = bookRepository,
        bookSourceRepository = bookSourceRepository,
        deleteBooksUseCase = deleteBooksUseCase,
        bookExportSettingsGateway = bookExportSettingsGateway,
        otherSettingsGateway = otherSettingsGateway,
        downloadCacheSettingsGateway = downloadCacheSettingsGateway,
    )
}
