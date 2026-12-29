package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Dao
interface OrionDao {
    // Conversations
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE title LIKE '%' || :query || '%' OR modelId LIKE '%' || :query || '%' ORDER BY updatedAt DESC")
    fun searchConversations(query: String): Flow<List<ConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Update
    suspend fun updateConversation(conversation: ConversationEntity)

    @Query("DELETE FROM conversations WHERE id = :conversationId")
    suspend fun deleteConversation(conversationId: Long)

    @Query("DELETE FROM chat_messages WHERE conversationId = :conversationId")
    suspend fun deleteMessagesForConversation(conversationId: Long)

    @Query("DELETE FROM conversations")
    suspend fun clearAllConversations()

    @Query("DELETE FROM chat_messages")
    suspend fun clearAllChatMessages()

    // Chat Messages
    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
    fun observeMessages(conversationId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE content LIKE '%' || :query || '%' ORDER BY timestamp DESC")
    fun searchMessages(query: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp DESC LIMIT 100")
    suspend fun getRecentMessagesSnapshot(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    // Agent Tasks & Steps
    @Query("SELECT * FROM agent_tasks ORDER BY updatedAt DESC")
    fun observeAgentTasks(): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM agent_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getAgentTaskById(taskId: Long): AgentTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAgentTask(task: AgentTaskEntity): Long

    @Update
    suspend fun updateAgentTask(task: AgentTaskEntity)

    @Query("DELETE FROM agent_tasks WHERE id = :taskId")
    suspend fun deleteAgentTask(taskId: Long)

    @Query("SELECT * FROM agent_steps WHERE taskId = :taskId ORDER BY stepOrder ASC")
    fun observeStepsForTask(taskId: Long): Flow<List<AgentStepEntity>>

    @Query("SELECT * FROM agent_steps WHERE taskId = :taskId ORDER BY stepOrder ASC")
    suspend fun getStepsForTaskSnapshot(taskId: Long): List<AgentStepEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAgentStep(step: AgentStepEntity): Long

    @Update
    suspend fun updateAgentStep(step: AgentStepEntity)

    // Audit Logs
    @Query("SELECT * FROM audit_logs WHERE taskId = :taskId ORDER BY timestamp ASC")
    fun observeAuditLogsForTask(taskId: Long): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs ORDER BY timestamp DESC LIMIT 150")
    fun observeRecentAuditLogs(): Flow<List<AuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(log: AuditLogEntity): Long

    @Query("DELETE FROM audit_logs")
    suspend fun clearAllAuditLogs()

    @Query("DELETE FROM agent_tasks")
    suspend fun clearAllAgentTasks()

    @Query("DELETE FROM agent_steps")
    suspend fun clearAllAgentSteps()

    // Memory Facts
    @Query("SELECT * FROM memory_facts ORDER BY isPinned DESC, createdAt DESC")
    fun observeMemoryFacts(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts WHERE title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%' OR linkedProviderId LIKE '%' || :query || '%' ORDER BY isPinned DESC, createdAt DESC")
    fun searchMemoryFacts(query: String): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC")
    suspend fun getAllMemoryFactsSnapshot(): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemoryFact(fact: MemoryFactEntity): Long

    @Update
    suspend fun updateMemoryFact(fact: MemoryFactEntity)

    @Query("DELETE FROM memory_facts WHERE id = :factId")
    suspend fun deleteMemoryFact(factId: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun clearAllMemoryFacts()

    // Custom Model Endpoints
    @Query("SELECT * FROM custom_model_endpoints ORDER BY createdAt DESC")
    fun observeCustomEndpoints(): Flow<List<CustomModelEndpointEntity>>

    @Query("SELECT * FROM custom_model_endpoints")
    suspend fun getCustomEndpointsSnapshot(): List<CustomModelEndpointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomEndpoint(endpoint: CustomModelEndpointEntity)

    @Query("DELETE FROM custom_model_endpoints WHERE modelId = :modelId")
    suspend fun deleteCustomEndpoint(modelId: String)
}

@Database(
    entities = [
        ConversationEntity::class,
        ChatMessageEntity::class,
        AgentTaskEntity::class,
        AgentStepEntity::class,
        AuditLogEntity::class,
        MemoryFactEntity::class,
        CustomModelEndpointEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class OrionDatabase : RoomDatabase() {
    abstract fun orionDao(): OrionDao

    companion object {
        const val DATABASE_NAME = "orion_agent_runtime.db"

        @Volatile
        private var INSTANCE: OrionDatabase? = null

        fun getInstance(context: Context): OrionDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = context.applicationContext
                    val sqlCipherFactory = com.example.data.local.crypto.OrionSqlCipherSupport
                        .createOpenHelperFactory(appContext, DATABASE_NAME)
                    val instance = Room.databaseBuilder(
                        appContext,
                        OrionDatabase::class.java,
                        DATABASE_NAME
                    )
                        .openHelperFactory(sqlCipherFactory)
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .build()
                    INSTANCE = instance
                    CoroutineScope(Dispatchers.IO).launch {
                        runCatching { seedInitialDataIfNeeded(instance.orionDao()) }
                    }
                    instance
                }
            }
        }

        /**
         * Returns the encrypted [OrionDatabase] when SQLCipher and Android Keystore are
         * available, or null when unavailable (never downgrades to plaintext disk storage).
         */
        fun getInstanceOrNull(context: Context): OrionDatabase? =
            try {
                getInstance(context)
            } catch (t: Throwable) {
                android.util.Log.w("OrionDatabase", "Encrypted database unavailable: ${t.javaClass.simpleName}: ${t.message}")
                null
            }

        private suspend fun seedInitialDataIfNeeded(dao: OrionDao) {
            // Enforce AI-Provider-Only Chat History Policy: purge any local DB chat rows on startup
            dao.clearAllChatMessages()
            dao.clearAllConversations()

            val existingFacts = dao.getAllMemoryFactsSnapshot()
            if (existingFacts.isNotEmpty()) return

            val now = System.currentTimeMillis()

            // Seed ORION Safety & Architecture Directives (zero fabricated execution logs or tasks)
            dao.insertMemoryFact(
                MemoryFactEntity(
                    category = "WORKFLOW",
                    title = "Never Overwrite Original Weights or Checkpoints",
                    content = "SPIKE missions must always preserve teacher weights and create new timestamped checkpoint folders.",
                    linkedModelId = "gemini-2.5-flash",
                    linkedProviderId = "GEMINI",
                    isPinned = true,
                    createdAt = now - 3600_000L
                )
            )
            dao.insertMemoryFact(
                MemoryFactEntity(
                    category = "PREFERENCE",
                    title = "Mandatory Approval on Auth, CAPTCHA & Drive Mount",
                    content = "Pause execution and require explicit human approval before OAuth, Google Drive mount, MFA/CAPTCHA, or destructive edits.",
                    linkedModelId = "gemini-2.5-flash",
                    linkedProviderId = "GEMINI",
                    isPinned = true,
                    createdAt = now - 1800_000L
                )
            )
        }
    }
}
