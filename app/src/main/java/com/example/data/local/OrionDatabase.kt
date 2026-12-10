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
        @Volatile
        private var INSTANCE: OrionDatabase? = null

        fun getInstance(context: Context): OrionDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    OrionDatabase::class.java,
                    "orion_agent_runtime.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                CoroutineScope(Dispatchers.IO).launch {
                    seedInitialDataIfNeeded(instance.orionDao())
                }
                instance
            }
        }

        private suspend fun seedInitialDataIfNeeded(dao: OrionDao) {
            val existingFacts = dao.getAllMemoryFactsSnapshot()
            if (existingFacts.isNotEmpty()) return

            val now = System.currentTimeMillis()

            // Seed Model-Linked Memory Facts (Gemini, Claude, ChatGPT, Local Ollama)
            dao.insertMemoryFact(
                MemoryFactEntity(
                    category = "MODEL_LINKED",
                    title = "Execution Profile Preference",
                    content = "Prefer PRO execution profile with intermediate OCR verification when performing multi-step system settings or browser research workflows.",
                    linkedModelId = "gemini-4-hydrogen",
                    linkedProviderId = "GEMINI",
                    isPinned = true,
                    createdAt = now - 3600_000L
                )
            )
            dao.insertMemoryFact(
                MemoryFactEntity(
                    category = "WORKFLOW",
                    title = "Structured Action Safety Policy",
                    content = "Auto-execute read-only intents (OPEN_URL, WEB_SEARCH, CLIPBOARD_COPY) and require explicit user confirmation for external sharing or system alarm mutations.",
                    linkedModelId = "claude-3-5-sonnet-latest",
                    linkedProviderId = "ANTHROPIC",
                    isPinned = true,
                    createdAt = now - 2400_000L
                )
            )
            dao.insertMemoryFact(
                MemoryFactEntity(
                    category = "PREFERENCE",
                    title = "Multi-Model Synthesis Context",
                    content = "Maintain shared conversation memory across connected Gemini, Claude, and ChatGPT models so switching providers preserves task context.",
                    linkedModelId = "gpt-4o",
                    linkedProviderId = "OPENAI",
                    isPinned = false,
                    createdAt = now - 1200_000L
                )
            )

            // Seed Initial Conversation
            val convId = dao.insertConversation(
                ConversationEntity(
                    title = "Artemis Architecture & Device Perception Briefing",
                    modelId = "gemini-4-hydrogen",
                    providerId = "GEMINI",
                    updatedAt = now - 600_000L,
                    messageCount = 2
                )
            )
            dao.insertMessage(
                ChatMessageEntity(
                    conversationId = convId,
                    role = "USER",
                    content = "Summarize how Orion's 12-component Artemis runtime separates AI reasoning from Android device actions.",
                    modelId = "gemini-4-hydrogen",
                    providerId = "GEMINI",
                    timestamp = now - 610_000L
                )
            )
            dao.insertMessage(
                ChatMessageEntity(
                    conversationId = convId,
                    role = "ASSISTANT",
                    content = "Orion enforces a strict zero-trust boundary between neural planning and Android OS execution:\n\n1. Intent & Task Planners decompose your goal into a validated JSON Action Schema (`OPEN_APP`, `OPEN_URL`, `WEB_SEARCH`, `SHARE_CONTENT`, `SET_TIMER`, `ANALYZE_SCREEN`).\n2. Permission Evaluator & Safety Gate verify manifest capabilities and pause for user approval on sensitive actions.\n3. Screen Observer & Verification Engine capture supporting evidence and prevent infinite action loops.",
                    modelId = "gemini-4-hydrogen",
                    providerId = "GEMINI",
                    latencyMs = 310L,
                    isSamplePlaceholder = true,
                    timestamp = now - 600_000L
                )
            )

            // Seed Initial Verified Agent Task Trace
            val taskId = dao.insertAgentTask(
                AgentTaskEntity(
                    goal = "Inspect system connectivity and prepare Android developer documentation search",
                    profile = "PRO",
                    modelId = "gemini-4-hydrogen",
                    status = "COMPLETED",
                    currentStepIndex = 3,
                    totalSteps = 3,
                    retryCount = 0,
                    checkpointNote = "Checkpoint 3/3 verified via package & intent resolver.",
                    finalReport = "PRO Profile Execution Report: All 3 structured steps verified in 420ms with zero retries and deterministic intent evidence.",
                    createdAt = now - 900_000L,
                    updatedAt = now - 890_000L
                )
            )
            dao.insertAgentStep(
                AgentStepEntity(
                    taskId = taskId,
                    stepOrder = 1,
                    title = "Evaluate Device & Network State",
                    actionType = "INSPECT_DEVICE_CONTEXT",
                    targetPackageOrUri = "android.net.ConnectivityManager",
                    payloadJson = """{"check":"network_capabilities","require_active":true}""",
                    safetyLevel = "SAFE_AUTO",
                    verificationRule = "Confirm active network interface or local loopback readiness",
                    status = "VERIFIED",
                    executionResult = "Network interface validated",
                    supportingEvidence = "Evidence[IntentResolver]: Active transport verified; zero permission violations.",
                    durationMs = 110L
                )
            )
            dao.insertAgentStep(
                AgentStepEntity(
                    taskId = taskId,
                    stepOrder = 2,
                    title = "Prepare Structured Documentation Query",
                    actionType = "CLIPBOARD_COPY",
                    targetPackageOrUri = "clipboard://orion/query",
                    payloadJson = """{"label":"Orion Query","text":"Android MediaProjection & WindowManager Architecture"}""",
                    safetyLevel = "SAFE_AUTO",
                    verificationRule = "Verify primary clip description matches payload label",
                    status = "VERIFIED",
                    executionResult = "Copied structured query to Android Clipboard",
                    supportingEvidence = "Evidence[ClipboardManager]: Clip length=51 chars verified.",
                    durationMs = 140L
                )
            )
            dao.insertAgentStep(
                AgentStepEntity(
                    taskId = taskId,
                    stepOrder = 3,
                    title = "Verify Browser Intent Resolution",
                    actionType = "VERIFY_INTENT_TARGET",
                    targetPackageOrUri = "https://developer.android.com",
                    payloadJson = """{"action":"android.intent.action.VIEW","uri":"https://developer.android.com"}""",
                    safetyLevel = "SAFE_AUTO",
                    verificationRule = "Confirm Activity handler exists in PackageManager",
                    status = "VERIFIED",
                    executionResult = "Activity target resolved cleanly",
                    supportingEvidence = "Evidence[PackageManager]: Handler verified for https scheme.",
                    durationMs = 170L
                )
            )
            dao.insertAuditLog(
                AuditLogEntity(
                    taskId = taskId,
                    stepOrder = 1,
                    componentName = "1. Intent Understanding",
                    eventType = "INTENT_PARSED",
                    summary = "Parsed user goal into domain=SYSTEM_RESEARCH with confidence=0.98",
                    evidencePayload = """{"domain":"SYSTEM_RESEARCH","profile":"PRO"}"""
                )
            )
            dao.insertAuditLog(
                AuditLogEntity(
                    taskId = taskId,
                    stepOrder = 3,
                    componentName = "9. Verification Engine",
                    eventType = "CHECKPOINT_VERIFIED",
                    summary = "All 3 steps passed post-condition verification with zero loop anomalies.",
                    evidencePayload = """{"verifiedSteps":3,"retries":0,"loopDetected":false}"""
                )
            )
        }
    }
}
