package com.godguard.app.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class RecommendedAppLimit(
    val packageName: String,
    val appLabel: String,
    val recommendedDailyMinutes: Int,
    val rationale: String
)

data class SafeLimitRecommendation(
    val summary: String,
    val targetTotalDailyMinutes: Int,
    val items: List<RecommendedAppLimit>
)

@Serializable
private data class RawSafeLimitsPayload(
    val summary: String = "",
    val targetTotalDailyMinutes: Int = 60,
    val limits: List<RawLimitItem> = emptyList()
)

@Serializable
private data class RawLimitItem(
    val packageName: String,
    val appLabel: String = "",
    val recommendedDailyMinutes: Int,
    val rationale: String = ""
)

object SafeLimitParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(rawText: String, knownPackages: Set<String>): Result<SafeLimitRecommendation> {
        val cleaned = extractJsonObject(rawText)
            ?: return Result.failure(IllegalArgumentException("AI response did not contain valid JSON."))

        return runCatching {
            val payload = json.decodeFromString(RawSafeLimitsPayload.serializer(), cleaned)
            val validItems = payload.limits
                .filter { it.packageName in knownPackages }
                .map {
                    RecommendedAppLimit(
                        packageName = it.packageName,
                        appLabel = it.appLabel.ifBlank { it.packageName },
                        recommendedDailyMinutes = it.recommendedDailyMinutes.coerceIn(5, 240),
                        rationale = it.rationale.trim()
                    )
                }
            if (validItems.isEmpty() && payload.summary.isBlank()) {
                throw IllegalArgumentException("AI response contained no usable limits.")
            }
            SafeLimitRecommendation(
                summary = payload.summary.trim().ifBlank { "Suggested daily safe limits for studying." },
                targetTotalDailyMinutes = payload.targetTotalDailyMinutes.coerceIn(10, 600),
                items = validItems
            )
        }
    }

    private fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val withoutFences = trimmed
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = withoutFences.indexOf('{')
        val end = withoutFences.lastIndexOf('}')
        if (start == -1 || end <= start) return null
        return withoutFences.substring(start, end + 1)
    }
}
