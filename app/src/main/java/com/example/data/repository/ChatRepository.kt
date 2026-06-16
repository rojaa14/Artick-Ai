package com.example.data.repository

import com.example.BuildConfig
import com.example.data.local.ChatDao
import com.example.data.remote.Content
import com.example.data.remote.GenerateContentRequest
import com.example.data.remote.GenerationConfig
import com.example.data.remote.Part
import com.example.data.remote.RetrofitClient
import com.example.data.remote.Schema
import com.example.data.remote.SchemaProperty
import com.example.model.ChatMessage
import com.example.model.ChatSession
import com.example.model.SourceReference
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.flow.Flow
import java.lang.reflect.Type

@JsonClass(generateAdapter = true)
data class ArcticResponse(
    val answer: String,
    val references: List<SourceReference>? = null
)

class ChatRepository(private val chatDao: ChatDao) {
    private val moshi = Moshi.Builder().build()
    private val responseAdapter: JsonAdapter<ArcticResponse> = moshi.adapter(ArcticResponse::class.java)
    private val listType: Type = Types.newParameterizedType(List::class.java, SourceReference::class.java)
    private val referencesAdapter: JsonAdapter<List<SourceReference>> = moshi.adapter(listType)

    val allSessions: Flow<List<ChatSession>> = chatDao.getAllSessions()

    fun getMessagesForSession(sessionId: Long): Flow<List<ChatMessage>> =
        chatDao.getMessagesForSession(sessionId)

    suspend fun createSession(title: String): Long {
        return chatDao.insertSession(ChatSession(title = title))
    }

    suspend fun deleteSession(sessionId: Long) {
        chatDao.deleteSessionWithMessages(sessionId)
    }

    suspend fun insertMessage(message: ChatMessage): Long {
        return chatDao.insertMessage(message)
    }

    suspend fun sendMessage(sessionId: Long, userText: String, previousMessages: List<ChatMessage>) {
        // 1. Insert user message to local database first
        val userMsgId = chatDao.insertMessage(
            ChatMessage(
                sessionId = sessionId,
                sender = "user",
                text = userText
            )
        )

        // 2. Insert pending message for Arctic to show typing indicator
        val arcticPendingMessageId = chatDao.insertMessage(
            ChatMessage(
                sessionId = sessionId,
                sender = "arctic",
                text = "...",
                isPending = true
            )
        )

        // 3. Match format of previous context messages
        val apiContents = mutableListOf<Content>()
        
        // Take at most 10 recent messages for conversational flow keeping context short & fast
        previousMessages.takeLast(10).forEach { msg ->
            if (!msg.isError && !msg.isPending) {
                // Standard role string of Gemini API is 'user' or 'model'
                val role = if (msg.sender == "user") "user" else "model"
                
                // For 'model' role, we submit just the pure text answer, not our custom wrapper JSON
                val baseText = if (msg.sender == "arctic") {
                    try {
                        val parsed = responseAdapter.fromJson(msg.text)
                        parsed?.answer ?: msg.text
                    } catch (e: Exception) {
                        msg.text
                    }
                } else {
                    msg.text
                }
                apiContents.add(
                    Content(parts = listOf(Part(text = baseText)))
                )
            }
        }
        
        // Add active prompt
        apiContents.add(Content(parts = listOf(Part(text = userText))))

        // 4. System Instruction for Arctic Bot
        val systemInstructionText = """
            You are Arctic, an advanced search-grounded AI chatbot assistant in a style similar to Google and You.com.
            You speak with professional, helpful, and concise composure, defaulting to Indonesian unless the user communicates in another language.
            
            Strict structural requirement:
            1. For factual questions, explanations, or search tasks, provide a high-quality, comprehensive answer using markdown formatting (bold headers, clean spacing, clear bullet points).
            2. You MUST reference and cite 2 to 4 realistic web sources, articles, developer portals, or documentation platforms.
            3. If the chat is a casual or simple greeting (e.g., "Hello", "How are you?"), answer warmly and leave the references list empty.
            4. Your output MUST strictly match the requested JSON schema with keys: "answer" and "references".
        """.trimIndent()

        // 5. Formulate API Json Schema
        val schema = Schema(
            type = "OBJECT",
            properties = mapOf(
                "answer" to SchemaProperty(
                    type = "STRING",
                    description = "The detailed markdown response explaining the answer to the user query."
                ),
                "references" to SchemaProperty(
                    type = "ARRAY",
                    items = Schema(
                        type = "OBJECT",
                        properties = mapOf(
                            "title" to SchemaProperty(type = "STRING", description = "A concise title of the references source, e.g., 'Kotlin Official Docs'."),
                            "url" to SchemaProperty(type = "STRING", description = "The verified URL or documentation link of the source."),
                            "snippet" to SchemaProperty(type = "STRING", description = "A summary of what this website provides that supports the explanation.")
                        ),
                        required = listOf("title", "url", "snippet")
                    ),
                    description = "A list of 2 to 4 reliable web and documentation source citations."
                )
            ),
            required = listOf("answer", "references")
        )

        val config = GenerationConfig(
            responseMimeType = "application/json",
            responseSchema = schema,
            temperature = 0.3f
        )

        val req = GenerateContentRequest(
            contents = apiContents,
            generationConfig = config,
            systemInstruction = Content(parts = listOf(Part(text = systemInstructionText)))
        )

        try {
            val apiKey = BuildConfig.GEMINI_API_KEY
            if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
                throw IllegalStateException("API Key is missing or default placeholder. Silakan masukkan GEMINI_API_KEY Anda di panel Secrets AI Studio!")
            }

            val apiResponse = RetrofitClient.service.generateContent(apiKey, req)
            val responseText = apiResponse.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: throw IllegalStateException("Diterima respon kosong dari klaster komputasi Arctic.")

            // Formulate state write-back
            var textToSave = responseText
            var referencesJsonToSave: String? = null

            try {
                val parsedResponse = responseAdapter.fromJson(responseText)
                if (parsedResponse != null) {
                    textToSave = parsedResponse.answer
                    referencesJsonToSave = parsedResponse.references?.let { referencesAdapter.toJson(it) }
                }
            } catch (jsonErr: Exception) {
                // Graceful fallback for non-structured text
                textToSave = responseText
            }

            chatDao.updateMessage(
                ChatMessage(
                    id = arcticPendingMessageId,
                    sessionId = sessionId,
                    sender = "arctic",
                    text = textToSave,
                    referencesJson = referencesJsonToSave,
                    isPending = false,
                    isError = false
                )
            )

        } catch (e: Exception) {
            e.printStackTrace()
            chatDao.updateMessage(
                ChatMessage(
                    id = arcticPendingMessageId,
                    sessionId = sessionId,
                    sender = "arctic",
                    text = "Gagal memproses jawaban dari Arctic: ${e.localizedMessage ?: "Koneksi Bermasalah"}",
                    isPending = false,
                    isError = true
                )
            )
        }
    }

    fun deserializeReferences(json: String?): List<SourceReference> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            referencesAdapter.fromJson(json) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }
}
