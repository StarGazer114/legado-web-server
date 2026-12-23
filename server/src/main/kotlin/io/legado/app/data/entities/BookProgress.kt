package io.legado.app.data.entities

data class BookProgress(
    val name: String = "",
    val author: String = "",
    val durChapterIndex: Int = 0,
    val durChapterPos: Int = 0,
    val durChapterTime: Long = 0L,
    val durChapterTitle: String? = null,
) {
    constructor(book: Book) : this(
        name = book.name,
        author = book.author,
        durChapterIndex = book.durChapterIndex,
        durChapterPos = book.durChapterPos,
        durChapterTime = book.durChapterTime,
        durChapterTitle = book.durChapterTitle,
    )
}
