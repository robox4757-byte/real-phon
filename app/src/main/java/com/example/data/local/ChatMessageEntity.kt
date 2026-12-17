package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val role: String, // "user", "assistant", "system"
    val content: String,
    val isCommand: Boolean = false,
    val linkedProjectId: Long? = null,
    val isSamplePlaceholder: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
