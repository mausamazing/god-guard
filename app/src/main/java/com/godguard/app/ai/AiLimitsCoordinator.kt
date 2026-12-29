package com.godguard.app.ai

import com.godguard.app.data.AppRepository
import com.godguard.app.engine.BlockingEngine
import com.godguard.app.engine.LimitEditResult
import com.godguard.app.model.DeviceRole

data class AiApplySummary(
    val appliedCount: Int,
    val queuedCount: Int,
    val skippedManagedCount: Int
)

object AiLimitsCoordinator {
    suspend fun applyRecommendations(
        items: List<RecommendedAppLimit>,
        repository: AppRepository,
        role: DeviceRole,
        maintenanceActive: Boolean
    ): AiApplySummary {
        var applied = 0
        var queued = 0
        var skippedManaged = 0
        for (item in items) {
            val minutes = item.recommendedDailyMinutes.coerceIn(5, 240)
            val existing = repository.getDailyLimit(item.packageName)
            when (val res = BlockingEngine.applyLimitEdit(
                existing = existing,
                newLimitMinutes = minutes,
                role = role,
                isAdminRemote = false,
                maintenanceActive = maintenanceActive,
                packageName = item.packageName,
                appLabel = item.appLabel
            )) {
                is LimitEditResult.Immediate -> {
                    repository.upsertDailyLimit(res.rule.copy(updatedBy = "gemini_ai"))
                    applied++
                }
                is LimitEditResult.QueuedNextDay -> {
                    repository.upsertDailyLimit(res.rule)
                    queued++
                }
                LimitEditResult.RequiresAdminRequest -> skippedManaged++
                LimitEditResult.Removed -> Unit
            }
        }
        return AiApplySummary(applied, queued, skippedManaged)
    }
}
