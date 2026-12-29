package com.godguard.app.engine

object TypingChallenge {
    val phrases: List<String> = listOf(
        "Discipline is the quiet decision to protect my future focus from a momentary impulse. I am pausing this study session deliberately, knowing that every uninterrupted hour moves me closer to the goals I genuinely care about instead of what merely distracts me right now, and I take full responsibility for choosing wisely.",
        "When I choose to close a distracting app, I am not giving up enjoyment; I am reclaiming attention for work that truly matters. Real progress arrives through steady, patient effort long after the urge to scroll or check something trivial has faded away, leaving me calmer, sharper, and far more confident tomorrow.",
        "My attention is finite and valuable, and I refuse to trade an afternoon of meaningful learning for ten minutes of empty novelty. If this interruption is genuinely urgent, typing every single character carefully gives my mind quiet space to verify that choice before handing control over to another screen or feed.",
        "Focus feels uncomfortable only during the first few minutes before curiosity takes over. Staying committed right now builds the mental stamina that makes difficult chapters manageable, exams calmer, and free time genuinely satisfying afterward, instead of filling my evening with regret over wasted hours.",
        "Quick shortcuts always feel harmless in the moment, yet they quietly erode the momentum I worked hard to establish today. I choose deliberate effort over effortless distraction, and I will unlock only after proving this pause is truly necessary and worth interrupting the deep concentration I already built.",
        "Strong habits are forged precisely when willpower dips and an easy exit seems tempting. By slowing down to transcribe this entire paragraph accurately without rushing, I acknowledge the real difference between an authentic emergency and simple impatience with quiet, demanding concentration during study hours.",
        "Every completed study block leaves lasting confidence, whereas every broken promise trains me to negotiate with distraction tomorrow. I want to finish what I started today with honesty, clarity, and respect for my own schedule and ambitions, refusing to let a passing urge decide what kind of student I become.",
        "Scrolling promises relief from effort, yet it leaves my brain more tired and my tasks untouched. Returning to the page in front of me for another focused stretch is far simpler and vastly more rewarding than starting over again later tonight while wishing I had kept the study commitment I made earlier.",
        "There is no urgent reward hiding behind an infinite feed or another casual notification. The work waiting on my desk deserves my undivided presence, and typing these words carefully reminds me that I remain fully in charge of my own decisions rather than reacting automatically to boredom or restless habit.",
        "Progress rarely looks dramatic while it is happening; it looks like choosing the boring, necessary step again and again. Even when studying feels slow, each quiet minute compounds into real understanding that no rushed cramming session or lucky guess could ever replace when the final exam day arrives.",
        "If I unlock right now for a trivial reason, tomorrow me inherits the stress I tried to dodge today. Taking sixty honest seconds to read and reproduce every single letter of this paragraph gives my better judgment room to speak louder than a passing craving for noise, novelty, or mindless endless scrolling.",
        "True freedom means being able to follow through on a commitment I made to myself with a clear head. I set this boundary because I care about my future, and I will only cross it after confirming that this moment genuinely calls for an exception rather than merely escaping a tough chapter for five minutes."
    )

    fun pickPhrase(seed: Int): String {
        val idx = ((seed % phrases.size) + phrases.size) % phrases.size
        return phrases[idx]
    }

    fun matchesExact(expected: String, typed: String): Boolean {
        return expected == typed
    }
}
