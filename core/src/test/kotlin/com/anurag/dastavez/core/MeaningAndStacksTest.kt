package com.anurag.dastavez.core

import com.anurag.dastavez.core.meaning.MeaningClassifier
import com.anurag.dastavez.core.meaning.TextEmbedder
import com.anurag.dastavez.core.meaning.MeaningLabels
import com.anurag.dastavez.core.meaning.MeaningLabel
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.classify.*
import com.anurag.dastavez.core.meaning.*
import com.anurag.dastavez.core.stacks.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** All names, documents and numbers here are made up. */
class MeaningAndStacksTest {
    /** Stands in for the real model: texts that share words get similar numbers. */
    private val wordEmbedder = TextEmbedder { text ->
        FloatArray(4096).also { v ->
            text.substringAfter("text: ").lowercase().split(Regex("[^a-z]+")).filter { it.length > 3 }
                .forEach { v[Math.floorMod(it.hashCode(), v.size)] += 1f }
        }
    }
    private fun judge(text: String, name: String = "scan.pdf", embedder: TextEmbedder = wordEmbedder) = runBlocking {
        Judge(RuleBasedClassifier(), MeaningClassifier(embedder)).judge(ClassificationInput(text, name, Categories.defaults))
    }

    private val passport = "Passport application receipt and appointment letter listing the documents to bring for the application. "

    @Test fun worksWithoutTheModel() {
        val result = judge("Motor insurance policy, chassis number, two wheeler", embedder = { null })
        assertEquals("Insurance", result.classification?.type)
        assertEquals(Confidence.GOOD, result.confidence)
        assertNull(judge("nothing useful here at all", embedder = { null }).classification)
    }

    @Test fun agreementIsStrong() {
        val result = judge("Motor insurance policy for a bike with premium, own damage and third party cover. Chassis number. Two wheeler package")
        assertEquals("Insurance", result.classification?.type)
        assertEquals(Confidence.STRONG, result.confidence)
    }

    @Test fun disagreementAsksInsteadOfGuessing() {
        // Words that fool the insurance rule, inside something else entirely.
        val result = judge("Train or flight ticket and boarding for a journey. Flight ticket journey. insurance policy chassis train ticket journey boarding flight")
        assertEquals("Insurance", result.classification?.type)
        assertEquals("Ticket", result.alternative?.type)
        assertEquals(Confidence.WEAK, result.confidence)
    }

    @Test fun modelSuggestsNewCategory() {
        val result = judge("Vaccination card and veterinary record of a dog. Vaccination veterinary record given on this visit for the dog")
        assertEquals("Pets", result.classification?.category)
        assertEquals(Classification.Source.MODEL, result.classification?.source)
    }

    @Test fun ordinaryPapersAreLeftAlone() =
        assertNull(judge("Restaurant menu with dishes and prices, dishes of the restaurant menu, prices include taxes for dishes").classification)

    @Test fun shortTextSkipsTheModel() = assertNull(judge("Pets dog card").classification)

    @Test fun savingNeedsConfidenceAndOwnership() {
        fun may(source: Classification.Source, confidence: Confidence, level: AutoSaveLevel, owner: Ownership = Ownership.MINE,
                category: String = "Bike", alternative: Classification? = null, model: Boolean = true): Boolean {
            val found = Classification("t", category, "RC", source = source)
            return Judge.maySaveAlone(Judgement(found, confidence, alternative), owner, level, model, Categories.defaults)
        }
        val rules = Classification.Source.RULES; val meaning = Classification.Source.MODEL
        AutoSaveLevel.entries.forEach { level ->
            assertFalse(may(rules, Confidence.STRONG, level, owner = Ownership.NAME_NOT_FOUND))
            assertFalse(may(rules, Confidence.STRONG, level, owner = Ownership.OTHER_VEHICLE))
            assertFalse(may(rules, Confidence.WEAK, level))
            assertFalse(may(meaning, Confidence.STRONG, level, category = "Pets"))
            assertFalse(may(rules, Confidence.GOOD, level, alternative = Classification("x", "y", "z", source = meaning)))
            assertTrue(may(rules, Confidence.STRONG, level))
        }
        assertFalse(may(rules, Confidence.GOOD, AutoSaveLevel.CAREFUL))
        assertTrue(may(rules, Confidence.GOOD, AutoSaveLevel.CAREFUL, model = false))
        assertTrue(may(rules, Confidence.GOOD, AutoSaveLevel.BALANCED))
        assertFalse(may(meaning, Confidence.GOOD, AutoSaveLevel.BALANCED))
        assertTrue(may(meaning, Confidence.STRONG, AutoSaveLevel.BALANCED))
        assertTrue(may(meaning, Confidence.GOOD, AutoSaveLevel.RELAXED))
    }

    @Test fun everyLabelIsUnderstood() {
        val rules = RuleBasedClassifier()
        val input = ClassificationInput("", "f.pdf", Categories.defaults)
        MeaningLabels.all.filter { it.type.isNotBlank() && it.category == null }.forEach {
            assertNotNull(it.type, rules.describe(it.type, input, Classification.Source.MODEL))
        }
        assertTrue(passport.isNotBlank())
    }

    private val marks = "central board secondary school examination statement marks candidate mother father english hindi mathematics science social result pass division controller examinations 095 088 091 077 2015"
    private fun doc(id: Long, type: String, text: String = "", number: String? = null, expiry: Long? = null, pdf: Boolean = false, category: String = "Education",
                    main: Boolean = false, alone: Boolean = false) =
        StackDocument(id, type, category, text, number, expiry, pdf, id, main, alone)

    @Test fun sameMarksheetStacks() {
        val noisy = marks.replace("mathematics", "mathemotics").replace("088", "08B")
        val stack = Stacks.build(listOf(doc(1, "Class 10 Marksheet", noisy), doc(2, "Class 10 Marksheet", marks, pdf = true), doc(3, "Class 12 Marksheet", marks)))
        assertEquals(listOf(Stack(2, listOf(1)), Stack(3)), stack)
    }

    @Test fun payslipsOfDifferentMonthsStayApart() {
        val words = "company salary slip employee name designation department basic house allowance provident fund deductions net pay bank account "
        assertEquals(2, Stacks.build(listOf(doc(1, "Payslip", words + "50000 1800 48200 2026 11 30"), doc(2, "Payslip", words + "52000 1900 50100 2025 12 31"))).size)
    }

    @Test fun lastYearsInsuranceIsAnOlderVersion() {
        val stacks = Stacks.build(listOf(
            doc(1, "Insurance", "a", "XX00AB0001", 100, category = "Bike"), doc(2, "Insurance", "b", "XX00AB0001", 465, category = "Bike"),
            doc(3, "Insurance", "c", "XX00CD0002", 465, category = "Car"),
        ))
        assertEquals(listOf(Stack(2, older = listOf(1)), Stack(3)), stacks)
    }

    @Test fun cardsMatchByNumber() {
        assertEquals(1, Stacks.build(listOf(doc(1, "Aadhaar", "0000 1111 2222"), doc(2, "Aadhaar", "No 000011112222"))).size)
        assertEquals(2, Stacks.build(listOf(doc(1, "Aadhaar", "0000 1111 2222"), doc(2, "Aadhaar", "3333 1111 2222"))).size)
        assertEquals(1, Stacks.build(listOf(doc(1, "RC", number = "XX00AB0001"), doc(2, "RC", number = "XX00AB0001"))).size)
        assertEquals(2, Stacks.build(listOf(doc(1, "RC"), doc(2, "RC"))).size)
    }

    @Test fun theUsersChoicesWin() {
        val a = doc(1, "Class 10 Marksheet", marks, main = true); val b = doc(2, "Class 10 Marksheet", marks, pdf = true)
        assertEquals(1L, Stacks.build(listOf(a, b)).single().main)
        assertEquals(2, Stacks.build(listOf(a, b.copy(standsAlone = true))).size)
    }

    @Test fun theModelCanStopAMatchByBikeNameButNeverForceOne() {
        val bike = Vehicle("Bike", "XX00AB0001", "Classic 350")
        val text = "Invoice for Classic 350 with enough other words around it so that the model has something to read here."
        val described = MeaningLabels.all
        // One direction per label, so each paper points exactly at the label that it is about.
        fun result(about: MeaningLabel) = runBlocking {
            val embedder = TextEmbedder { asked ->
                val at = described.indexOfFirst { asked.endsWith(it.description) }.let { if (it < 0) described.indexOf(about) else it }
                FloatArray(described.size) { if (it == at) 1f else 0f }
            }
            Judge(RuleBasedClassifier(), MeaningClassifier(embedder))
                .judge(ClassificationInput(text, "f.pdf", Categories.defaults, ownVehicles = mapOf(bike.number to bike)))
        }
        val sale = result(described.first { it.type == "Invoice" })
        assertEquals(Confidence.STRONG, sale.confidence)
        assertEquals(bike.number, sale.classification?.vehicleNumber)
        val phone = result(described.first { it.type == "Warranty" })
        assertEquals("Warranty", phone.alternative?.type)
        assertEquals(Confidence.WEAK, phone.confidence)
        assertEquals(null, result(described.first { it.type.isBlank() }).classification)
    }
}
