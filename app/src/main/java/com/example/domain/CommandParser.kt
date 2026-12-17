package com.example.domain

import kotlin.math.ceil

sealed interface ParsedUserInput {
    data class Chat(val message: String) : ParsedUserInput
    data class VideoCommand(val prompt: String, val totalSeconds: Int) : ParsedUserInput
    data class InvalidCommand(val errorMessage: String) : ParsedUserInput
}

data class ClipSummaryItem(
    val clipIndex: Int,
    val durationSeconds: Int,
    val status: String, // "PLANNED", "RENDERING", "DOWNLOADED", "STITCHED", "FAILED", "CONFIG_REQUIRED"
    val scenePrompt: String
)

object CommandParser {
    const val MAX_CLIP_SECONDS = 10
    const val MIN_TOTAL_SECONDS = 1
    const val MAX_TOTAL_SECONDS = 30

    fun parse(rawInput: String): ParsedUserInput {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParsedUserInput.InvalidCommand("Enter a message or VIDEO: [prompt] | [seconds].")
        }

        if (!trimmed.uppercase().startsWith("VIDEO:")) {
            return ParsedUserInput.Chat(trimmed)
        }

        val payload = trimmed.substring(6).trim()
        if (payload.isEmpty()) {
            return ParsedUserInput.InvalidCommand(
                "Format error. Use: VIDEO: [prompt] | [seconds] (1–30s)."
            )
        }

        val parts = payload.split("|")
        val prompt = parts[0].trim()
        if (prompt.isEmpty()) {
            return ParsedUserInput.InvalidCommand(
                "Missing video prompt. Example: VIDEO: A futuristic chess match | 15"
            )
        }

        val seconds = if (parts.size > 1) {
            val rawSeconds = parts[1].trim()
            val parsed = rawSeconds.toIntOrNull()
            if (parsed == null) {
                return ParsedUserInput.InvalidCommand(
                    "Invalid duration \"$rawSeconds\". Enter a whole number from 1 to 30."
                )
            }
            parsed
        } else {
            10
        }

        if (seconds < MIN_TOTAL_SECONDS || seconds > MAX_TOTAL_SECONDS) {
            return ParsedUserInput.InvalidCommand(
                "Video duration must be between 1 and 30 seconds (requested ${seconds}s)."
            )
        }

        return ParsedUserInput.VideoCommand(prompt = prompt, totalSeconds = seconds)
    }

    fun splitDurationIntoClips(totalSeconds: Int): List<Int> {
        val clamped = totalSeconds.coerceIn(MIN_TOTAL_SECONDS, MAX_TOTAL_SECONDS)
        val count = ceil(clamped / MAX_CLIP_SECONDS.toDouble()).toInt()
        val result = ArrayList<Int>(count)
        var remaining = clamped
        repeat(count) {
            val current = minOf(MAX_CLIP_SECONDS, remaining)
            result.add(current)
            remaining -= current
        }
        return result
    }
}
