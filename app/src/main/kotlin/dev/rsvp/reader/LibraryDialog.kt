package dev.rsvp.reader

import android.content.Context

object LibraryDialog {
    fun show(
        context: Context,
        palette: ThemePalette,
        books: List<BookRecord>,
        activeBookId: String?,
        onSelectBook: (BookRecord) -> Unit,
        onOpenFile: () -> Unit,
        onDeleteBook: (BookRecord) -> Unit,
    ) {
        val builder =
            UiKit
                .alertDialogBuilder(context, palette)
                .setTitle(R.string.library_title)
                .setPositiveButton(R.string.library_open_file) { _, _ -> onOpenFile() }
                .setNegativeButton(R.string.library_close, null)

        if (books.isEmpty()) {
            builder.setMessage(R.string.library_empty)
        } else {
            val labels =
                books
                    .map { b ->
                        val authorPart = if (b.author.isNotEmpty()) "${b.author} • " else ""
                        val activeMark = if (b.id == activeBookId) "▶ " else ""
                        "$activeMark${b.title}\n$authorPart${b.format} • ${b.progressPercent}%"
                    }.toTypedArray()

            builder.setItems(labels) { _, which -> onSelectBook(books[which]) }
            builder.setNeutralButton(R.string.library_delete) { _, _ ->
                showDeletePicker(context, palette, books, onDeleteBook)
            }
        }

        builder.show()
    }

    private fun showDeletePicker(
        context: Context,
        palette: ThemePalette,
        books: List<BookRecord>,
        onDeleteBook: (BookRecord) -> Unit,
    ) {
        val titles = books.map { "${it.title} (${it.format})" }.toTypedArray()
        UiKit
            .alertDialogBuilder(context, palette)
            .setTitle(R.string.library_delete_title)
            .setItems(titles) { _, which -> onDeleteBook(books[which]) }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }
}
