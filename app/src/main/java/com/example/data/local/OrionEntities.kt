package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val modelId: String,
    val providerId: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val messageCount: Int = 0
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String, // "USER", "ASSISTANT", "SYSTEM"
    val content: String,
    val modelId: String,
    val providerId: String,
    val attachedImageUri: String? = null,
    val ocrSummary: String? = null,
    val latencyMs: Long = 0L,
    val isSamplePlaceholder: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "agent_tasks")
data class AgentTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goal: String,
    val profile: String, // "FLASH" or "PRO"
    val modelId: String,
    val status: String, // "IDLE", "PLANNING", "AWAITING_CONFIRMATION", "EXECUTING", "PAUSED", "VERIFYING", "COMPLETED", "FAILED", "CANCELLED"
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val retryCount: Int = 0,
    val checkpointNote: String = "",
    val finalReport: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "agent_steps")
data class AgentStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val stepOrder: Int,
    val title: String,
    val actionType: String, // Structured Action Schema type
    val targetPackageOrUri: String,
    val payloadJson: String,
    val safetyLevel: String, // "SAFE_AUTO" or "SENSITIVE_CONFIRM"
    val verificationRule: String,
    val status: String, // "PENDING", "AWAITING_USER", "RUNNING", "VERIFIED", "RECOVERED", "FAILED", "SKIPPED"
    val executionResult: String = "",
    val supportingEvidence: String = "",
    val durationMs: Long = 0L,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val stepOrder: Int,
    val componentName: String, // 1..12 ARTEMIS Component Name
    val eventType: String,
    val summary: String,
    val evidencePayload: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // "PREFERENCE", "WORKFLOW", "MODEL_LINKED", "DEVICE_CONTEXT"
    val title: String,
    val content: String,
    val linkedModelId: String,
    val linkedProviderId: String,
    val isPinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_model_endpoints")
data class CustomModelEndpointEntity(
    @PrimaryKey val modelId: String,
    val providerId: String,
    val displayName: String,
    val baseUrl: String,
    val authHeaderName: String = "Authorization",
    val supportsStreaming: Boolean = true,
    val supportsVision: Boolean = false,
    val supportsTools: Boolean = true,
    val supportsStructuredOutput: Boolean = true,
    val isLocalInference: Boolean = false,
    val lastTestedLatencyMs: Long = -1L,
    val lastTestStatus: String = "UNTESTED",
    val createdAt: Long = System.currentTimeMillis()
)
