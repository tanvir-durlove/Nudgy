package com.nextgentool.nudgy.ai

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A10 — the pure voice-language helpers in [VoiceAssistantManager].
 *
 * Honest ceiling: Robolectric cannot drive a real SpeechRecognizer or
 * TextToSpeech, so CI proves only the seams — which locale a code
 * maps to, and which decision a supported-languages list yields. The
 * ordered broadcast + timeout inside [VoiceAssistantManager.checkLanguageSupported]
 * and the real TTS `setLanguage` call are code-reviewed, not
 * CI-proven; the device checks (brief §5) are Tanvir's. `speak()`
 * has no caller, so there is no device flow for TTS either — the
 * locale mapping below is its only testable surface.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceAssistantManagerTest {

    @Test
    fun `localeForVoiceLanguage maps bn-BD and en-US`() {
        assertEquals(
            Locale.forLanguageTag("bn-BD"),
            VoiceAssistantManager.localeForVoiceLanguage("bn-BD")
        )
        assertEquals(Locale.US, VoiceAssistantManager.localeForVoiceLanguage("en-US"))
    }

    @Test
    fun `isLanguageSupported matches the exact tag`() {
        assertTrue(VoiceAssistantManager.isLanguageSupported(listOf("bn-BD", "en-US"), "bn-BD"))
        assertTrue(VoiceAssistantManager.isLanguageSupported(listOf("en-US"), "en-US"))
    }

    @Test
    fun `isLanguageSupported matches the base language`() {
        // Recognizers vary in how specific their tags are — "bn"
        // covers "bn-BD" and "en" covers "en-US".
        assertTrue(VoiceAssistantManager.isLanguageSupported(listOf("bn"), "bn-BD"))
        assertTrue(VoiceAssistantManager.isLanguageSupported(listOf("en"), "en-US"))
    }

    @Test
    fun `isLanguageSupported rejects an absent language`() {
        assertFalse(VoiceAssistantManager.isLanguageSupported(listOf("en-US"), "bn-BD"))
        assertFalse(VoiceAssistantManager.isLanguageSupported(emptyList(), "bn-BD"))
    }
}
