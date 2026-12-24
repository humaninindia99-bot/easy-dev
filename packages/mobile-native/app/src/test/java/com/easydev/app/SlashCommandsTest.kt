package com.easydev.app

import com.easydev.app.domain.SlashAction
import com.easydev.app.domain.SlashCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlashCommandsTest {

    @Test
    fun `palette opens only for slash partial without spaces`() {
        assertEquals("", SlashCommands.paletteQuery("/"))
        assertEquals("mo", SlashCommands.paletteQuery("/mo"))
        assertNull(SlashCommands.paletteQuery("/model gpt"))
        assertNull(SlashCommands.paletteQuery("hello /model"))
        assertNull(SlashCommands.paletteQuery(""))
    }

    @Test
    fun `filter ranks prefix before substring`() {
        val names = SlashCommands.filter("m").map { it.name }
        assertTrue(names.indexOf("model") < names.indexOf("terminal"))
        assertEquals(listOf("mcp"), SlashCommands.filter("mcp").map { it.name })
        assertEquals(SlashCommands.ALL.size, SlashCommands.filter("").size)
    }

    @Test
    fun `all required commands exist`() {
        val names = SlashCommands.ALL.map { it.name }.toSet()
        listOf(
            "help", "model", "agent", "terminal", "git", "files", "share",
            "export", "fork", "undo", "mcp", "skills", "todos",
        ).forEach { assertTrue("missing /$it", it in names) }
    }

    @Test
    fun `parse submitted with argument and aliases`() {
        val parsed = SlashCommands.parseSubmitted("/undo now please")
        assertEquals(SlashAction.UNDO, parsed?.first?.action)
        assertEquals("now please", parsed?.second)
        assertEquals(
            SlashAction.MODEL,
            SlashCommands.parseSubmitted("/models")?.first?.action,
        )
        // /run and /image carry their argument into the chat.
        val run = SlashCommands.parseSubmitted("/run ls -la")
        assertEquals(SlashAction.RUN, run?.first?.action)
        assertEquals("ls -la", run?.second)
        val image = SlashCommands.parseSubmitted("/image a red car")
        assertEquals(SlashAction.IMAGE, image?.first?.action)
        assertEquals("a red car", image?.second)
        assertNull(SlashCommands.parseSubmitted("/unknownthing"))
        assertNull(SlashCommands.parseSubmitted("just a message"))
        assertNull(SlashCommands.parseSubmitted("/"))
    }
}
