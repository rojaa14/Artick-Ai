package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.repository.ChatRepository
import com.example.model.ChatMessage
import com.example.model.ChatSession
import com.example.model.SourceReference
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(application: Application, private val repository: ChatRepository) : AndroidViewModel(application) {

    private val _selectedSessionId = MutableStateFlow<Long?>(null)
    val selectedSessionId: StateFlow<Long?> = _selectedSessionId.asStateFlow()

    val sessions: StateFlow<List<ChatSession>> = repository.allSessions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val messages: StateFlow<List<ChatMessage>> = _selectedSessionId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repository.getMessagesForSession(id)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    fun updateInputText(text: String) {
        _inputText.value = text
    }

    init {
        viewModelScope.launch {
            // Auto-select the first available session if present
            sessions.collect { sessionList ->
                if (sessionList.isNotEmpty() && _selectedSessionId.value == null) {
                    _selectedSessionId.value = sessionList.first().id
                }
            }
        }
    }

    fun selectSession(sessionId: Long) {
        _selectedSessionId.value = sessionId
    }

    fun createNewSession(title: String = "Percakapan Baru") {
        viewModelScope.launch {
            val newId = repository.createSession(title)
            _selectedSessionId.value = newId
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            repository.deleteSession(sessionId)
            if (_selectedSessionId.value == sessionId) {
                _selectedSessionId.value = sessions.value.firstOrNull { it.id != sessionId }?.id
            }
        }
    }

    fun sendMessage() {
        val prompt = _inputText.value.trim()
        if (prompt.isEmpty()) return

        val sessionId = _selectedSessionId.value
        _inputText.value = "" // Clear input instantly for snappy feedback

        viewModelScope.launch {
            val targetSessionId = if (sessionId == null) {
                val firstWord = if (prompt.length > 20) prompt.take(20) + "..." else prompt
                val newId = repository.createSession(firstWord)
                _selectedSessionId.value = newId
                newId
            } else {
                sessionId
            }

            val previousSnapshot = messages.value
            repository.sendMessage(targetSessionId, prompt, previousSnapshot)
        }
    }

    fun deserializeReferences(json: String?): List<SourceReference> {
        return repository.deserializeReferences(json)
    }

    companion object {
        fun provideFactory(application: Application): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val db = AppDatabase.getDatabase(application)
                val repo = ChatRepository(db.chatDao())
                return ChatViewModel(application, repo) as T
            }
        }
    }
}
