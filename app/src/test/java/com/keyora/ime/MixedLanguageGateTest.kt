package com.keyora.ime

import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * PRD v-next P0 release gate: 100 realistic mixed Banglish, English, and Bangla chat sentences
 * must type with zero unwanted autocorrections, literal keep options on the strip, undo/learning
 * safety, remembered Avro choices, and non-destructive dictionary export/import.
 */
class MixedLanguageGateTest {
    private fun asset(name: String) = File("src/main/assets/$name").bufferedReader()
    private val english = Dictionary(asset("words.txt"))
    private val bangla = Dictionary(asset("bangla.txt"))
    private val next = asset("next.txt").useLines(WordSuggestions::readNext)
    private fun freshModel() = UserModel(null).apply {
        listOf("banglish.txt", "romanized.txt").forEach { f -> asset(f).useLines { loadPack(it) } }
    }

    private val mixedSentences = listOf(
        // 1–35: Everyday Banglish chat (Messenger / WhatsApp / Facebook style)
        "ami valo achi, tumi kemon acho?",
        "ajke bashay thakbo, baire ber hobo na",
        "tumi ki ekhon free acho naki busy?",
        "bhai kothay acho, taratari asho",
        "dupur er khabar khaichi, khub moja chilo",
        "kal sokale campus e jete hobe",
        "ami tomake pore call dicchi, ekhon class e achi",
        "ei jinish ta amar khub pochondo hoise",
        "kalke bristi hoise tai rasta kharap chilo",
        "ratre ghum hoy nai, matha betha kortese",
        "dost ajke cha khabi naki coffee?",
        "amra shobai mile cox's bazar jabo",
        "taka poysha ekhon hat e nai, pore dibo",
        "tumi kobe bari jaba eid er chuti te?",
        "ammu boleche bazar theke alu piyaj niye ashte",
        "ekta boro kahini hoye geche, shuno",
        "amar phone er charge shesh hoye jacche",
        "eta kintu thik hoy nai bhai",
        "shob thik thakle kal dekha hobe",
        "kalke poriksha ache, ekhono kichu pori nai",
        "boi ta khuje pacchi na, kothay rakhlam",
        "gorom e obostha kharap, pani dao",
        "daktar dekhaiso naki ekhono oshudh khao nai?",
        "bhalo kore ghumao, sokale uthte hobe",
        "chele ta khub shanto ar bhodro",
        "meye tar gaan shune mon bhalo hoye gelo",
        "juta jora notun kinlam, dekho kemon lagche",
        "bari ferar shomoy jam e atke porchi",
        "na bhai, ami oi dike jabo na",
        "ha thik ache, ami ready hoye thakbo",
        "tumi ekhono keno asho nai?",
        "choto belar kotha mone pore gelo",
        "notun jama pore eid e ghurte jabo",
        "sundor akash, ajke rod nai",
        "amar matha ekdom kaj korche na",

        // 36–80: Mixed Banglish + English in the same sentence
        "ami kal office e jabo, meeting ta important",
        "ajke project deadline ache, please help koro",
        "file ta email kore diyechi, check kore dekho",
        "zoom link ta group e share koro",
        "amar laptop ta hang kortese, restart dite hobe",
        "internet slow, video call kora jacche na",
        "tumi ki assignment ta submit korcho?",
        "presentation slide gulo almost ready",
        "boss bollo ajke report ta send korte",
        "server down chilo, ekhon ticket solve hoise",
        "delivery boy phone dise, order ta ashce",
        "discount coupon code ta kaj korche na",
        "online payment fail hoise, bkash e try korbo",
        "movie ticket duita book kore felchi",
        "traffic jam er karone 15 minute late hobo",
        "gym e jete parbo na, body pain korche",
        "exam er result next week publish hobe",
        "pdf ta download kore print diye dao",
        "screenshot niye pathao, ami dekhe dicchi",
        "password reset korlam, kintu login hocche na",
        "new update ta install korle fast kaj kore",
        "backup niye rakho, data loss hote pare",
        "battery drain beshi hocche, dark mode on koro",
        "google map e location ta send kore dao",
        "ajke uber paowa jacche na, cng te chole ashbo",
        "office theke ferar pothe milk ar bread nibo",
        "weekend e friends der sathe dinner plan ache",
        "salary ashle ekta new phone kinbo",
        "design ta clean lagche, font size ektu barate hobe",
        "bug ta fix kore github e push korchi",
        "pull request ta review kore merge kore dao",
        "meeting reschedule hoise, kal morning e hobe",
        "class cancel hoye geche, so bashay firchi",
        "restaurant er food quality khub bhalo chilo",
        "wifi router off kore abar on koro",
        "message seen kore reply dao na keno?",
        "photo gulo drive e upload kore link dio",
        "certificate er photo copy lagbe tomorrow",
        "client feedback ektu change korte bolse",
        "release build ready, emulator e test korbo",
        "browser cache clear kore abar try koro",
        "charging cable ta khuje pacchi na",
        "invoice ta mail e attach kore pathiye dao",
        "team lunch ajke 2 tar dike start hobe",
        "privacy policy clear, kono tracking nai",

        // 81–100: Bangla script mixed with English & punctuation
        "আমি আজকে office এ যাচ্ছি।",
        "তুমি কি meeting টা attend করবে?",
        "আমার laptop টা অনেক slow কাজ করছে",
        "আজকে খুব বৃষ্টি হচ্ছে, traffic jam বেশি",
        "file টা email করে দিয়েছি, check করো",
        "আমি ভালো আছি, তুমি কেমন আছো?",
        "কালকে exam আছে, একটু study করতে হবে",
        "phone এর battery শেষ হয়ে যাচ্ছে",
        "নতুন update টা খুব fast এবং clean",
        "আমরা সবাই মিলে dinner করতে যাবো",
        "তোমার message পেয়ে খুব ভালো লাগলো",
        "project টা প্রায় শেষ, শুধু testing বাকি",
        "দয়া করে location টা share করো",
        "আজকের class টা cancel হয়েছে",
        "আমি একটু পরে call করবো",
        "ডাক্তার দেখিয়ে medicine নিয়ে আসছি",
        "এই theme টা দেখতে অনেক সুন্দর",
        "ধন্যবাদ ভাই, অনেক help হলো",
        "সময় মতো পৌঁছাতে না পারলে message দিও",
        "কাজ শেষ করে বাসায় ফিরছি।"
    )

    @Test fun mixed100SentencesHaveZeroUnwantedAutocorrections() {
        assertEquals(100, mixedSentences.size)
        val model = freshModel()
        val unwanted = mutableListOf<String>()

        for ((index, sentence) in mixedSentences.withIndex()) {
            val tokens = sentence.split(Regex("\\s+"))
            for (i in tokens.indices) {
                val prefix = tokens.take(i + 1).joinToString(" ").trimEnd(',', '.', '?', '!', '।', ':', ';')
                val word = TextRules.trailingWord(prefix)
                if (word.isEmpty() || !TextRules.isPlainWord(prefix)) continue
                val fixed = WordSuggestions.correction(prefix, english, model)
                // Pure casing fixes (pdf -> PDF, google -> Google, wifi -> WiFi) are formatting, not word replacements
                if (fixed != null && !fixed.equals(word, ignoreCase = true)) {
                    unwanted += "#${index + 1} '$word' -> '$fixed' in \"$sentence\""
                }
            }
        }
        assertTrue("Unexpected autocorrections:\n${unwanted.joinToString("\n")}", unwanted.isEmpty())
    }

    @Test fun lowercaseWordsAreNotForcedIntoEnglishProperNounsWithBanglishOn() {
        val model = freshModel()
        assertNull(WordSuggestions.correction("salary ashle", english, model))
        assertNull(WordSuggestions.correction("my friend tanvir", english, model))
        // Pure casing fixes like "monday" -> "Monday" still work
        assertEquals("Monday", WordSuggestions.correction("on monday", english, model))
    }

    @Test fun literalTypedWordIsAlwaysKeptOnStrip() {
        val model = freshModel()
        val missing = mutableListOf<String>()
        val samples = listOf(
            "ami kal ofice",
            "I typed Teh",
            "see teh",
            "ami man",
            "the man",
            "ajke meetign",
            "my friend zxyw",
            "going to th"
        )
        for (before in samples) {
            val typed = TextRules.trailingWord(before)
            val result = WordSuggestions.suggest(before, english, model, next = next, bangla = bangla)
            if (typed !in result.words) {
                missing += "'$typed' missing from ${result.words} for \"$before\""
            }
        }
        assertTrue("Missing literal keep options:\n${missing.joinToString("\n")}", missing.isEmpty())
    }

    @Test fun englishTyposInMixedSentencesCanBeUndoneAndLearned() {
        val model = freshModel()
        val cases = listOf(
            "ajke meetign" to "meeting",
            "ami kal office e jabo, meeting ta importnat" to "important",
            "tumi ki assignmnt" to "assignment"
        )
        for ((before, expected) in cases) {
            val typed = TextRules.trailingWord(before)
            val fixed = WordSuggestions.correction(before, english, model)
            assertEquals(before, expected, fixed)
            val strip = WordSuggestions.suggest(before, english, model, next = next, bangla = bangla).words
            assertTrue("Literal '$typed' must stay on strip beside '$fixed': $strip", typed in strip)
            // After one-backspace undo, Keyora learns the typed word so it is never corrected again
            model.record(TextRules.previousWord(before), typed, UserModel.KNOWN_AFTER)
            assertNull("Learned '$typed' must not be corrected again", WordSuggestions.correction(before, english, model))
        }
    }

    @Test fun rememberedAvroChoicesPersistAcrossExportAndMergeImport() {
        val source = UserModel(null).apply {
            repeat(3) { record("ami", "Rajshahi") }
            choose("korchi", "কর্চি")
        }
        val exported = source.export()
        val target = UserModel(null).apply {
            record(null, "existing")
        }
        val imported = target.mergeImport(exported)
        assertTrue(imported >= 1)
        assertTrue("Existing word must survive mergeImport", target.uses("existing") == 1)
        assertEquals("Rajshahi", target.complete("raj", 3, "ami").first())
        assertEquals("কর্চি", target.choiceFor("korchi"))
        // Re-importing the same TSV is idempotent (does not double counts)
        target.mergeImport(exported)
        assertEquals(3, target.uses("Rajshahi"))
    }

    @Test fun mergeImportAcceptsPlainWordListsAndSkipsComments() {
        val model = UserModel(null)
        val count = model.mergeImport("# my custom words\n\nSylhet\nChattogram\ntwo words\n")
        assertEquals(2, count)
        assertTrue(model.isKnown("Sylhet"))
        assertTrue(model.isKnown("Chattogram"))
        assertEquals(0, model.mergeImport("   \n# only comments\n"))
        assertFalse(model.isKnown("two words"))
    }
}
