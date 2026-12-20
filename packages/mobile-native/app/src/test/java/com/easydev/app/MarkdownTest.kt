package com.easydev.app

import com.easydev.app.domain.DiffLines
import com.easydev.app.domain.Markdown
import com.easydev.app.domain.MdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {

    @Test fun parsesHeadingParagraphAndCode() {
        val blocks = Markdown.parse("# Title\n\nHello **world**\n\n```kotlin\nval x = 1\n```\n")
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MdBlock.Heading)
        assertEquals(1, (blocks[0] as MdBlock.Heading).level)
        assertTrue(blocks[1] is MdBlock.Paragraph)
        val code = blocks[2] as MdBlock.Code
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1", code.code)
    }

    @Test fun unclosedCodeFenceStillParses() {
        val blocks = Markdown.parse("```sh\ngit status")
        assertEquals(1, blocks.size)
        assertEquals("git status", (blocks[0] as MdBlock.Code).code)
    }

    @Test fun parsesBulletsOrderedQuoteRule() {
        val blocks = Markdown.parse("- one\n- two\n1. first\n> quoted\n---\n")
        assertEquals(5, blocks.size)
        assertEquals("one", (blocks[0] as MdBlock.Bullet).text)
        assertEquals(false, (blocks[0] as MdBlock.Bullet).ordered)
        assertEquals(true, (blocks[2] as MdBlock.Bullet).ordered)
        assertEquals(1, (blocks[2] as MdBlock.Bullet).index)
        assertTrue(blocks[3] is MdBlock.Quote)
        assertTrue(blocks[4] is MdBlock.Rule)
    }

    @Test fun inlineSpans() {
        val spans = Markdown.parseInline("a **bold** and `code` and [link](https://x.dev) *it*")
        val kinds = spans.map { it::class.simpleName }
        assertEquals(
            listOf("Text", "Bold", "Text", "Code", "Text", "Link", "Text", "Italic"),
            kinds,
        )
        val link = spans.filterIsInstance<Markdown.Span.Link>().single()
        assertEquals("link", link.text)
        assertEquals("https://x.dev", link.url)
    }

    @Test fun plainTextIsOneParagraph() {
        val blocks = Markdown.parse("just some text\nmore text")
        assertEquals(1, blocks.size)
        assertTrue((blocks[0] as MdBlock.Paragraph).text.contains("more text"))
    }

    @Test fun diffClassification() {
        val diff = """
            diff --git a/src/main.ts b/src/main.ts
            --- a/src/main.ts
            +++ b/src/main.ts
            @@ -1,2 +1,2 @@
            -old line
            +new line
             context
        """.trimIndent()
        val lines = DiffLines.parse(diff)
        assertEquals(DiffLines.Kind.FILE, lines[0].kind)
        assertEquals(DiffLines.Kind.HUNK, lines[3].kind)
        assertEquals(DiffLines.Kind.DEL, lines[4].kind)
        assertEquals(DiffLines.Kind.ADD, lines[5].kind)
        assertEquals(DiffLines.Kind.CONTEXT, lines[6].kind)
        assertEquals(listOf("src/main.ts"), DiffLines.changedFiles(diff))
    }
}
