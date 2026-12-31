package com.keyora.ime

import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Banglish typed on the English keyboard by someone who doesn't have Banglish among their languages (issue 3). */
class BanglishProtectionTest {
    private fun asset(name: String) = File("src/main/assets/$name").bufferedReader()
    private val english = Dictionary(asset("words.txt"))
    /** Banglish off loads only the spellings Avro needs. */
    private val model = UserModel(null).apply {
        listOf("banglish.txt", "romanized.txt").forEach { f -> asset(f).useLines { loadPack(it, spellingsOnly = true) } }
    }
    private val protected = ("ei ai to na ki je se ek dui tin ar o te e theke diye kore hobe ache nai chai jai khai boli dekhi " +
        "shuni bujhi jani pari lage mone ekhon tokhon kokhon keno kothay kemne kemon bhalo kharap onek kom beshi shob kichu keu " +
        "ami tumi apni tara amra tomra amar tomar apnar bhai bondhu ajke kalke ekhane okhane jekhane").split(' ')

    @Test fun protectedWordsStayAsTypedEverywhere() {
        val changed = protected.flatMap { w ->
            listOf(w, w.replaceFirstChar(Char::uppercaseChar), "I am at the $w", "Hello. $w", "ok, $w")
                .mapNotNull { before -> WordSuggestions.correction(before, english, model)?.let { "$before -> $it" } }
        }
        assertEquals(emptyList<String>(), changed)
    }

    @Test fun gentleWaitsUntilTheSentenceIsEnglish() {
        fun gentle(before: String) = WordSuggestions.correction(before, english, model, gentle = true)
        // Nothing to go by yet: a guess is only offered
        assertEquals("then", WordSuggestions.correction("thene", english, model))
        assertNull(gentle("thene"))
        assertEquals("then", gentle("this is the thene"))
        // Almost certain slips are fixed anywhere
        assertEquals("the", gentle("teh"))
        assertEquals("important", gentle("importnat"))
        assertEquals("I", gentle("i"))
        assertEquals("Monday", gentle("monday"))
    }
}
