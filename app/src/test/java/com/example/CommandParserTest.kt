package com.example

import com.example.domain.CommandParser
import com.example.domain.ParsedUserInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {

    @Test
    fun `parses standard chat message`() {
        val parsed = CommandParser.parse("Hello LowKey AI")
        assertTrue(parsed is ParsedUserInput.Chat)
        assertEquals("Hello LowKey AI", (parsed as ParsedUserInput.Chat).message)
    }

    @Test
    fun `parses VIDEO command with duration`() {
        val parsed = CommandParser.parse("VIDEO: A futuristic chess match | 25")
        assertTrue(parsed is ParsedUserInput.VideoCommand)
        val cmd = parsed as ParsedUserInput.VideoCommand
        assertEquals("A futuristic chess match", cmd.prompt)
        assertEquals(25, cmd.totalSeconds)
    }

    @Test
    fun `parses VIDEO command with default 10s duration`() {
        val parsed = CommandParser.parse("video: Neon skyline")
        assertTrue(parsed is ParsedUserInput.VideoCommand)
        val cmd = parsed as ParsedUserInput.VideoCommand
        assertEquals("Neon skyline", cmd.prompt)
        assertEquals(10, cmd.totalSeconds)
    }

    @Test
    fun `rejects out of range video duration`() {
        val parsed = CommandParser.parse("VIDEO: Too long | 45")
        assertTrue(parsed is ParsedUserInput.InvalidCommand)
    }

    @Test
    fun `splits 25 seconds into 10 10 5`() {
        assertEquals(listOf(10, 10, 5), CommandParser.splitDurationIntoClips(25))
    }
}
