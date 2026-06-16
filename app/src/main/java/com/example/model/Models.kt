package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class SourceReference(
    val title: String,
    val url: String,
    val snippet: String
)

@Entity(tableName = "chat_sessions")
data class ChatSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_messages")
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val sender: String, // "user" or "arctic"
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val referencesJson: String? = null, // Serialized JSON list of SourceReference
    val isPending: Boolean = false,
    val isError: Boolean = false
)
