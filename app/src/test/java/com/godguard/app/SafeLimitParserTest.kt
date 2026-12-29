package com.godguard.app

import com.godguard.app.ai.SafeLimitParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeLimitParserTest {

    private val known = setOf("com.instagram.android", "com.google.android.youtube")

    @Test
    fun parsesValidJsonAndClampsValuesAndDropsUnknownPackages() {
        val raw = """
            ```json
            {
              "summary": "Exam-safe limits for daily focus.",
              "targetTotalDailyMinutes": 45,
              "limits": [
                { "packageName": "com.instagram.android", "appLabel": "Instagram", "recommendedDailyMinutes": -5, "rationale": "Cut scrolling" },
                { "packageName": "com.google.android.youtube", "appLabel": "YouTube", "recommendedDailyMinutes": 999, "rationale": "Short lectures only" },
                { "packageName": "com.fake.unknown", "appLabel": "Fake", "recommendedDailyMinutes": 10, "rationale": "Ignored" }
              ]
            }
            ```
        """.trimIndent()

        val result = SafeLimitParser.parse(raw, known)
        assertTrue(result.isSuccess)
        val rec = result.getOrThrow()
        assertEquals("Exam-safe limits for daily focus.", rec.summary)
        assertEquals(2, rec.items.size)
        assertEquals(5, rec.items[0].recommendedDailyMinutes)
        assertEquals(240, rec.items[1].recommendedDailyMinutes)
    }

    @Test
    fun returnsFailureForMalformedOrEmptyResponse() {
        assertTrue(SafeLimitParser.parse("Sorry, I cannot help with that.", known).isFailure)
        assertTrue(SafeLimitParser.parse("", known).isFailure)
    }
}
