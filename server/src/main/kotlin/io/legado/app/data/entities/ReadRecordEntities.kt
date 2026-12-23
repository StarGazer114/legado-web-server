package io.legado.app.data.entities

/**
 * 1:1 schema match to legado-with-MD3 ReadRecord / ReadRecordDetail / ReadRecordSession
 * so backup*.zip exports & imports are seamlessly interchangeable with the Android app.
 */
data class ReadRecord(
    var deviceId: String = "",
    var bookName: String = "",
    var bookAuthor: String = "",
    var readTime: Long = 0L,
    var lastRead: Long = System.currentTimeMillis(),
)

data class ReadRecordDetail(
    var deviceId: String = "",
    var bookName: String = "",
    var bookAuthor: String = "",
    var date: String = "",
    var readTime: Long = 0L,
    var readWords: Long = 0L,
    var firstReadTime: Long = 0L,
    var lastReadTime: Long = 0L,
)

data class ReadRecordSession(
    var id: Long = 0L,
    var deviceId: String = "",
    var bookName: String = "",
    var bookAuthor: String = "",
    var bookUrl: String = "",
    var startTime: Long = 0L,
    var endTime: Long = 0L,
    var words: Long = 0L,
) {
    fun stableFingerprint(): String =
        listOf(deviceId, bookName, bookAuthor, bookUrl, startTime, endTime, words)
            .joinToString("\u0001")
}
