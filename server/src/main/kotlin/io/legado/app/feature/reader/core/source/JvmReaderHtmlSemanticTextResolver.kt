package io.legado.app.feature.reader.core.source

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Pure-JVM equivalent of AndroidReaderHtmlSemanticTextResolver (HtmlCompat.FROM_HTML_MODE_COMPACT).
 * Projects HTML into plain text with '\n' for block breaks/<br> and '\uFFFC' for <img> so UTF-16
 * offsets match Android Legado's durChapterPos.
 */
object JvmReaderHtmlSemanticTextResolver : ReaderHtmlSemanticTextResolver {

    private val blockTags = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
        "blockquote", "li", "pre", "tr", "hr", "section", "article",
    )

    override fun resolve(html: String): String {
        val doc = Jsoup.parseBodyFragment(html)
        val sb = StringBuilder()
        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    sb.append(node.text())
                }
                is Element -> {
                    val tag = node.normalName()
                    when (tag) {
                        "br" -> sb.append('\n')
                        "img" -> sb.append('\uFFFC')
                        "script", "style" -> Unit
                        else -> {
                            val isBlock = tag in blockTags
                            if (isBlock && sb.isNotEmpty() && sb.last() != '\n') {
                                sb.append('\n')
                            }
                            for (child in node.childNodes()) {
                                walk(child)
                            }
                            if (isBlock && sb.isNotEmpty() && sb.last() != '\n') {
                                sb.append('\n')
                            }
                        }
                    }
                }
            }
        }
        walk(doc.body())
        return sb.toString().trimEnd('\n')
    }
}
