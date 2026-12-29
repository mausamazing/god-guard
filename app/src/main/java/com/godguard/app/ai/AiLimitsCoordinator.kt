package com.godguard.app.ai

import com.godguard.app.data.AppRepository
import com.godguard.app.model.DailyLimitRule

object AiLimitsCoordinator {
    suspend fun applyRecommendations(
        items: List<RecommendedAppLimit>,
        repository: AppRepository
    ) {
        for (item in items) {
            val minutes = item.recommendedDailyMinutes.coerceIn(5, 240)
            repository.upsertDailyLimit(
                DailyLimitRule(
                    packageName = item.packageName,
                    appLabel = item.appLabel,
                    limitMinutes = minutes,
                    pendingLimitMinutes = null,
                    pendingRemove = false,
                    updatedBy = "gemini_ai"
                )
            )
        }
    }
}
