package com.example.orion.engine

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks active command jobs, per-command cancellation, emergency stop cancellation,
 * and a bounded in-memory audit history (no cloud userdata storage).
 */
class ExecutionResultManager(
    private val maxHistorySize: Int = 100,
) {
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()

    private val _resultsHistory = MutableStateFlow<List<ExecutionResult>>(emptyList())
    val resultsHistory: StateFlow<List<ExecutionResult>> = _resultsHistory.asStateFlow()

    private val _activeCommandIds = MutableStateFlow<Set<String>>(emptySet())
    val activeCommandIds: StateFlow<Set<String>> = _activeCommandIds.asStateFlow()

    fun registerActiveJob(commandId: String, job: Job) {
        activeJobs[commandId] = job
        _activeCommandIds.value = activeJobs.keys.toSet()
        job.invokeOnCompletion {
            activeJobs.remove(commandId)
            cancelledIds.remove(commandId)
            _activeCommandIds.value = activeJobs.keys.toSet()
        }
    }

    fun isCancelled(commandId: String): Boolean = commandId in cancelledIds

    fun cancelCommand(commandId: String): Boolean {
        cancelledIds.add(commandId)
        val job = activeJobs[commandId] ?: return false
        job.cancel()
        return true
    }

    fun cancelAll(reason: String = "Emergency stop engaged"): Int {
        var cancelledCount = 0
        activeJobs.forEach { (id, job) ->
            cancelledIds.add(id)
            job.cancel()
            cancelledCount++
        }
        activeJobs.clear()
        _activeCommandIds.value = emptySet()
        recordResult(
            ExecutionResult(
                commandId = "emergency_${System.currentTimeMillis()}",
                tool = "engine.emergency_stop",
                status = ExecutionStatus.EMERGENCY_STOPPED,
                summary = "$reason ($cancelledCount active command(s) cancelled).",
                errorCode = "EMERGENCY_STOP",
                clientName = "Orion Local Guard",
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        )
        return cancelledCount
    }

    fun recordResult(result: ExecutionResult): ExecutionResult {
        val updated = (listOf(result) + _resultsHistory.value).take(maxHistorySize)
        _resultsHistory.value = updated
        return result
    }

    fun getResultById(commandId: String): ExecutionResult? =
        _resultsHistory.value.firstOrNull { it.commandId == commandId }

    fun clearHistory() {
        _resultsHistory.value = emptyList()
    }
}
