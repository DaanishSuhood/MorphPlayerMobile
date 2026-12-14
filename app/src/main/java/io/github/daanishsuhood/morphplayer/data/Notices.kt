package io.github.daanishsuhood.morphplayer.data

import android.content.Context

/**
 * The licences bundled in the APK: LICENSE and THIRD-PARTY-NOTICES.md, copied from the repository root at build
 * time (see app/build.gradle.kts). The Licences screen shows them as these blocks. Only the Markdown those files
 * use is handled: headings, paragraphs, one table, links, `code`, **bold** and ``` blocks.
 */
object Notices {
    sealed interface Block {
        data class Heading(val text: String) : Block
        data class Paragraph(val text: String) : Block

        /** Licence text as its authors laid it out, line for line: one paragraph of it per block. */
        data class Preformatted(val text: String) : Block
    }

    fun load(context: Context): List<Block> {
        fun read(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }
        return listOf(Block.Heading("MorphPlayer's licence (MIT)")) + plain(read("LICENSE")) +
            parse(read("THIRD-PARTY-NOTICES.md"))
    }

    /** Text with no Markdown in it, such as LICENSE. */
    fun plain(text: String): List<Block> = preformatted(text.replace("\r\n", "\n").lines())

    fun parse(markdown: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = mutableListOf<String>()
        fun endParagraph() {
            if (paragraph.isEmpty()) return
            blocks += Block.Paragraph(inline(paragraph.joinToString(" ")))
            paragraph.clear()
        }

        val lines = markdown.replace("\r\n", "\n").lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.startsWith("```") -> {
                    endParagraph()
                    val body = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].startsWith("```")) body += lines[i++]
                    blocks += preformatted(body)
                }
                line.startsWith("#") -> {
                    endParagraph()
                    blocks += Block.Heading(inline(line.trimStart('#').trim()))
                }
                line.startsWith("|") -> {
                    endParagraph()
                    val cells = line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
                    // The row of dashes under a table's header is only layout.
                    if (!cells.all { it.isNotEmpty() && it.all { c -> c == '-' || c == ':' } }) {
                        blocks += Block.Paragraph(inline(cells.joinToString(" · ")))
                    }
                }
                line.isBlank() -> endParagraph()
                else -> paragraph += line.trim()
            }
            i++
        }
        endParagraph()
        return blocks
    }

    /** One block per paragraph, so a long licence scrolls without laying all of it out at once. */
    private fun preformatted(lines: List<String>): List<Block> {
        val blocks = mutableListOf<Block>()
        val current = mutableListOf<String>()
        fun end() {
            if (current.isNotEmpty()) blocks += Block.Preformatted(current.joinToString("\n"))
            current.clear()
        }
        for (line in lines) if (line.isBlank()) end() else current += line.trimEnd()
        end()
        return blocks
    }

    private val link = Regex("""\[([^\]]+)]\(([^)]+)\)""")

    /** Markdown inside a line, as plain text: a link keeps its address unless the text already shows it. */
    fun inline(text: String): String = text
        .replace(link) { match ->
            val (label, target) = match.destructured
            val bare = target.removePrefix("https://").removePrefix("http://").trimEnd('/')
            if (!target.startsWith("http") || bare == label) label else "$label ($target)"
        }
        .replace("**", "")
        .replace("`", "")
}
