package com.example.data.local

import kotlinx.coroutines.flow.Flow

class ChatRepository(private val chatDao: ChatDao) {
    fun observeMessages(): Flow<List<ChatMessageEntity>> = chatDao.observeMessages()

    suspend fun addMessage(message: ChatMessageEntity): Long = chatDao.insertMessage(message)

    suspend fun updateMessageContent(id: Long, content: String) =
        chatDao.updateMessageContent(id, content)

    suspend fun clearAll() = chatDao.clearAll()
}
