package io.legado.app.domain.usecase

import io.legado.app.domain.repository.BookDomainRepository
import io.legado.app.help.book.LocalBookArchiveManager

class UpdateBooksGroupUseCase(
    private val bookRepository: BookDomainRepository
) {

    suspend fun replaceGroup(bookUrls: Set<String>, groupId: Long) {
        updateGroups(bookUrls) { groupId }
    }

    suspend fun updateGroups(bookUrls: Set<String>, transform: (Long) -> Long) {
        if (bookUrls.isEmpty()) return
        val updateGroups = bookRepository.getBookGroupAssignments(bookUrls).mapNotNull { book ->
            val targetGroup = transform(book.group)
            if (targetGroup == book.group) {
                null
            } else if (LocalBookArchiveManager.relocateByBookUrl(book.bookUrl, targetGroup)) {
                // 归档管理器已把书籍重绑定到新 bookUrl 并写入目标分组，原主键不再更新
                null
            } else {
                book.copy(group = targetGroup)
            }
        }
        bookRepository.updateBookGroups(updateGroups)
    }
}
