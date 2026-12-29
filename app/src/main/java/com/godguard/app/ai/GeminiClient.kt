package com.godguard.app.ai

import com.godguard.app.model.AppUsageStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

object GeminiClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun requestSafeLimits(
        apiKey: String,
        model: String,
        stats: List<AppUsageStat>,
        studyGoal: String
    ): Result<SafeLimitRecommendation> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Add your Gemini API key first."))
        }
        val topStats = stats
            .filter { it.avgDailyMinutes > 0 || it.todayMinutes > 0 }
            .sortedByDescending { maxOf(it.avgDailyMinutes, it.todayMinutes) }
            .take(25)

        if (topStats.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Not enough app usage data yet. Grant Usage Access and use the phone normally for a bit."))
        }

        val knownPackages = topStats.map { it.packageName }.toSet()
        val usageJson = JsonArray(
            topStats.map {
                buildJsonObject {
                    put("packageName", JsonPrimitive(it.packageName))
                    put("appLabel", JsonPrimitive(it.appLabel))
                    put("avgDailyMinutes", JsonPrimitive(it.avgDailyMinutes))
                    put("todayMinutes", JsonPrimitive(it.todayMinutes))
                }
            }
        )

        val prompt = """
            You are a strict, realistic student productivity coach helping a student stay focused.
            Study goal: $studyGoal
            Here is their aggregated daily app usage (app labels, package names, and minutes only):
            $usageJson

            Recommend VERY safe, strict daily limits (in minutes, between 5 and 240) ONLY for distracting apps (social media, videos, games, shopping, casual browsing). Do NOT limit phone dialer, SMS, camera, maps, or clear study/productivity apps.
            Respond strictly with a single JSON object matching this exact schema:
            {
              "summary": "Short 1-2 sentence overview",
              "targetTotalDailyMinutes": 60,
              "limits": [
                {
                  "packageName": "exact.package.name.from.input",
                  "appLabel": "App Name",
                  "recommendedDailyMinutes": 15,
                  "rationale": "Short 1-line reason"
                }
              ]
            }
        """.trimIndent()

        val requestBodyObj = buildJsonObject {
            put("contents", JsonArray(listOf(
                buildJsonObject {
                    put("parts", JsonArray(listOf(
                        buildJsonObject { put("text", JsonPrimitive(prompt)) }
                    )))
                }
            )))
            put("generationConfig", buildJsonObject {
                put("temperature", JsonPrimitive(0.2))
                put("responseMimeType", JsonPrimitive("application/json"))
            })
        }

        val safeModel = model.trim().ifBlank { "gemini-3.5-flash-lite" }
            .takeIf { Regex("^[a-zA-Z0-9._-]+$").matches(it) }
            ?: "gemini-3.5-flash-lite"
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$safeModel:generateContent"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey.trim())
            .post(json.encodeToString(JsonObject.serializer(), requestBodyObj).toRequestBody(jsonMedia))
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("Gemini API error (${response.code}). Check your API key and internet connection.")
                }
                val root = json.parseToJsonElement(body).jsonObject
                val text = root["candidates"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")?.jsonPrimitive?.content
                    ?: throw IllegalStateException("Gemini returned an empty response.")
                SafeLimitParser.parse(text, knownPackages).getOrThrow()
            }
        }
    }
}
