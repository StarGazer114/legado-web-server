package io.legado.app.feature.reader.core.layout

enum class ReaderParagraphDecorationKind { QUOTE, BULLET }

data class ReaderParagraphDecoration(
    val kind: ReaderParagraphDecorationKind,
    val colorArgb: Int?,
    val sizePx: Float,
    val leadingOffsetPx: Float = 0f,
    val label: String? = null,
)

enum class ReaderTextAlignment { START, CENTER, END, JUSTIFY }
