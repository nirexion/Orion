package com.example.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * In-memory no-op [OrionDao] used only when SQLCipher/Android Keystore cannot be
 * initialized (for example JVM Robolectric tests or a broken hardware keystore).
 * Prevents startup crashes without falling back to plaintext disk storage.
 */
object OrionNoOpDao : OrionDao {
    override fun observeConversations(): Flow<List<ConversationEntity>> = flowOf(emptyList())
    override fun searchConversations(query: String): Flow<List<ConversationEntity>> = flowOf(emptyList())
    override suspend fun insertConversation(conversation: ConversationEntity): Long = 0L
    override suspend fun updateConversation(conversation: ConversationEntity) = Unit
    override suspend fun deleteConversation(conversationId: Long) = Unit
    override suspend fun deleteMessagesForConversation(conversationId: Long) = Unit
    override suspend fun clearAllConversations() = Unit
    override suspend fun clearAllChatMessages() = Unit

    override fun observeMessages(conversationId: Long): Flow<List<ChatMessageEntity>> = flowOf(emptyList())
    override fun searchMessages(query: String): Flow<List<ChatMessageEntity>> = flowOf(emptyList())
    override suspend fun getRecentMessagesSnapshot(): List<ChatMessageEntity> = emptyList()
    override suspend fun insertMessage(message: ChatMessageEntity): Long = 0L

    override fun observeAgentTasks(): Flow<List<AgentTaskEntity>> = flowOf(emptyList())
    override suspend fun getAgentTaskById(taskId: Long): AgentTaskEntity? = null
    override suspend fun insertAgentTask(task: AgentTaskEntity): Long = 0L
    override suspend fun updateAgentTask(task: AgentTaskEntity) = Unit
    override suspend fun deleteAgentTask(taskId: Long) = Unit

    override fun observeStepsForTask(taskId: Long): Flow<List<AgentStepEntity>> = flowOf(emptyList())
    override suspend fun getStepsForTaskSnapshot(taskId: Long): List<AgentStepEntity> = emptyList()
    override suspend fun insertAgentStep(step: AgentStepEntity): Long = 0L
    override suspend fun updateAgentStep(step: AgentStepEntity) = Unit

    override fun observeAuditLogsForTask(taskId: Long): Flow<List<AuditLogEntity>> = flowOf(emptyList())
    override fun observeRecentAuditLogs(): Flow<List<AuditLogEntity>> = flowOf(emptyList())
    override suspend fun insertAuditLog(log: AuditLogEntity): Long = 0L
    override suspend fun clearAllAuditLogs() = Unit
    override suspend fun clearAllAgentTasks() = Unit
    override suspend fun clearAllAgentSteps() = Unit

    override fun observeMemoryFacts(): Flow<List<MemoryFactEntity>> = flowOf(emptyList())
    override fun searchMemoryFacts(query: String): Flow<List<MemoryFactEntity>> = flowOf(emptyList())
    override suspend fun getAllMemoryFactsSnapshot(): List<MemoryFactEntity> = emptyList()
    override suspend fun insertMemoryFact(fact: MemoryFactEntity): Long = 0L
    override suspend fun updateMemoryFact(fact: MemoryFactEntity) = Unit
    override suspend fun deleteMemoryFact(factId: Long) = Unit
    override suspend fun clearAllMemoryFacts() = Unit

    override fun observeCustomEndpoints(): Flow<List<CustomModelEndpointEntity>> = flowOf(emptyList())
    override suspend fun getCustomEndpointsSnapshot(): List<CustomModelEndpointEntity> = emptyList()
    override suspend fun upsertCustomEndpoint(endpoint: CustomModelEndpointEntity) = Unit
    override suspend fun deleteCustomEndpoint(modelId: String) = Unit
}
