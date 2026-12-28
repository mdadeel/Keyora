package com.keyora.ime

import com.keyora.ime.features.GrammarCheck
import com.keyora.ime.voice.ReadAloud
import com.keyora.ime.voice.VoiceInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GrammarAndVoiceTest {

    @Test fun grammarChecksRepeatedWords() {
        assertEquals("the", GrammarCheck.check("see the the ")?.replacement)
        assertEquals("the the", GrammarCheck.check("see the the ")?.original)
        assertEquals(8, GrammarCheck.check("see the the ")?.replaceLength)
        assertNull(GrammarCheck.check("I had had "))
        assertNull(GrammarCheck.check("he said that that "))
    }

    @Test fun grammarChecksArticleAgreement() {
        assertEquals("an apple", GrammarCheck.check("ate a apple ")?.replacement)
        assertEquals("An hour", GrammarCheck.check("A hour ")?.replacement)
        assertEquals("a university", GrammarCheck.check("at an university ")?.replacement)
        assertEquals("a book", GrammarCheck.check("read an book ")?.replacement)
        assertNull(GrammarCheck.check("a university "))
        assertNull(GrammarCheck.check("an honest "))
        assertNull(GrammarCheck.check("an apple "))
    }

    @Test fun grammarChecksCommonPhrasesAndContractions() {
        assertEquals("should have", GrammarCheck.check("we should of ")?.replacement)
        assertEquals("there is", GrammarCheck.check("I think their is ")?.replacement)
        assertEquals("you're welcome", GrammarCheck.check("your welcome ")?.replacement)
        assertEquals("a lot", GrammarCheck.check("thanks alot ")?.replacement)
        assertEquals("don't", GrammarCheck.check("I dont ")?.replacement)
        assertEquals("I'm", GrammarCheck.check("im ")?.replacement)
        // Does not fire mid-word before a trailing space
        assertNull(GrammarCheck.check("a apple"))
        assertNull(GrammarCheck.check("dont"))
    }

    @Test fun voiceTranscriptFormatsEnglishPunctuationLive() {
        assertEquals(
            "Hello, how are you? I'm great! See you tomorrow.",
            VoiceInput.formatTranscript("Hello comma how are you question mark I'm great exclamation mark see you tomorrow period")
        )
        assertEquals(
            "first line\nSecond line.",
            VoiceInput.formatTranscript("first line new line second line full stop")
        )
    }

    @Test fun voiceTranscriptFormatsBanglaPunctuationLive() {
        assertEquals(
            "আমি ভালো আছি, তুমি কেমন আছো?",
            VoiceInput.formatTranscript("আমি ভালো আছি কমা তুমি কেমন আছো প্রশ্নবোধক", bangla = true)
        )
        assertEquals(
            "আজ বৃষ্টি হচ্ছে।",
            VoiceInput.formatTranscript("আজ বৃষ্টি হচ্ছে দাঁড়ি", bangla = true)
        )
    }

    @Test fun readAloudShapesPunctuationPausesWithoutBreakingDecimals() {
        assertEquals("Hello, world! Ready? Yes.", ReadAloud.formatForSpeech("Hello,world ! Ready ?Yes."))
        assertEquals("Price is 3.14 dollars.", ReadAloud.formatForSpeech("Price is 3.14 dollars."))
        assertEquals("", ReadAloud.formatForSpeech("   "))
    }

    @Test fun grammarKnowsUnWordsAcronymsAndLineBreaks() {
        assertNull(GrammarCheck.check("an unimportant "))
        assertNull(GrammarCheck.check("an uninvited "))
        assertNull(GrammarCheck.check("an FBI "))
        assertEquals("an unimportant", GrammarCheck.check("a unimportant ")?.replacement)
        assertNull("the same word on two lines", GrammarCheck.check("hello\nhello "))
    }

    @Test fun grammarKnowsSilentHAndOnerous() {
        for (right in listOf("an honorable ", "an honesty ", "an hourglass ", "an onerous ", "a one ", "a house ")) assertNull(right, GrammarCheck.check(right))
    }

    @Test fun voiceKeepsPunctuationNamesThatAreSpokenAbout() {
        for (said in listOf("a long period of time", "during this period", "it came to a full stop", "colon cancer", "the comma key"))
            assertEquals(said, VoiceInput.formatTranscript(said))
        assertEquals("I agree. See you", VoiceInput.formatTranscript("I agree period see you"))
        assertEquals("me duele el colon", VoiceInput.formatTranscript("me duele el colon", english = false))
        assertEquals("Hello\n", VoiceInput.formatTranscript("Hello new line"))
    }

    @Test fun voiceLeavesWordsThatContainPunctuationNames() {
        for (said in listOf("আমি দাঁড়িয়ে আছি", "দাম কমানো দরকার", "দাম কমাতে হবে"))
            assertEquals(said, VoiceInput.formatTranscript(said, bangla = true))
        assertEquals("open google.com now", VoiceInput.formatTranscript("open google.com now"))
    }
}
