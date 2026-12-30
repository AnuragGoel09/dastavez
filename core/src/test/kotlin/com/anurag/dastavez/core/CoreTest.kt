package com.anurag.dastavez.core

import com.anurag.dastavez.core.ai.*
import com.anurag.dastavez.core.classify.*
import com.anurag.dastavez.core.search.*
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** All documents and numbers here are made up. */
class CoreTest {
    private val categories = listOf("Bike", "Education", "House")
    private val rules = RuleBasedClassifier()

    private class FakeAi(private val answer: String) : AiProvider {
        var last: AiRequest? = null
        override suspend fun generate(request: AiRequest): String { last = request; return answer }
    }

    private fun input(text: String, vehicles: Map<String, String> = emptyMap()) =
        ClassificationInput(text, "file.pdf", categories, vehicles)

    private fun classify(text: String, ai: AiProvider? = null, vehicles: Map<String, String> = emptyMap()) =
        runBlocking { ClassifierChain(listOf(rules, AiClassifier { ai })).classify(input(text, vehicles)) }

    @Test fun carRcCreatesCarCategoryWithoutAi() {
        val ai = FakeAi("unused")
        val result = classify("CERTIFICATE OF REGISTRATION\nRegn No: XX 00 AB 0000\nVehicle Class: Motor Car (LMV)\nValid upto 05/03/2041", ai)
        val found = result.classification!!
        assertEquals("Car", found.category)
        assertEquals("Car RC", found.title)
        assertEquals("XX00AB0000", found.vehicleNumber)
        assertEquals(LocalDate.of(2041, 3, 5), found.expiry)
        assertTrue(found.isIdentity)
        assertNull(ai.last)
    }

    @Test fun bikeRcReusesBike() = assertEquals(
        "Bike", classify("Registration Certificate\nVehicle class: M-Cycle/Scooter").classification!!.category)

    @Test fun insuranceFollowsVehicleNumber() {
        val text = "Motor Insurance Policy\nRegistration No XX00AB0000\nPolicy valid till 12-Jan-2028"
        val found = classify(text, vehicles = mapOf("XX00AB0000" to "Car")).classification!!
        assertEquals("Car", found.category)
        assertEquals(LocalDate.of(2028, 1, 12), found.expiry)
    }

    @Test fun drivingLicenceWithVehicleClassesIsNotACar() {
        val found = classify("Union of India Driving Licence\nCOV: LMV, MCWG").classification!!
        assertEquals("Driving Licence", found.type)
        assertEquals("Identity", found.category)
    }

    @Test fun healthInsuranceIsNotVehicle() = assertEquals(
        "Health", classify("Family Health Insurance Policy schedule").classification!!.category)

    @Test fun aiCreatesNewCategory() {
        val ai = FakeAi("CATEGORY: Pets\nTITLE: Dog Vaccination Card\nTYPE: Vaccination\nEXPIRY: 2027-06-01")
        val found = classify("Vaccination record for Bruno the dog", ai).classification!!
        assertEquals("Pets", found.category)
        assertEquals(LocalDate.of(2027, 6, 1), found.expiry)
        assertEquals(Classification.Source.AI, found.source)
    }

    @Test fun aiReusesSimilarCategory() {
        val ai = FakeAi("CATEGORY: Home\nTITLE: Wifi Bill\nTYPE: Bill\nEXPIRY: NONE")
        assertEquals("House", classify("Wifi plan for the flat", ai).classification!!.category)
    }

    @Test fun identityTextNeverReachesAi() {
        val ai = FakeAi("CATEGORY: X\nTITLE: Y")
        assertNull(classify("Some form quoting 0000 0000 0000", ai).classification)
        assertEquals("Voter ID", classify("Election Commission photo card", ai).classification!!.type)
        assertNull(ai.last)
    }

    @Test fun badAiAnswerIsIgnored() = assertNull(classify("random text", FakeAi("Sorry, no idea")).classification)

    @Test fun aiFailureBecomesWarning() {
        val failing = object : AiProvider {
            override suspend fun generate(request: AiRequest): String = throw AiException("offline")
        }
        val result = classify("random text", failing)
        assertNull(result.classification)
        assertEquals("offline", result.warning)
    }

    @Test fun redactionIsAlwaysApplied() = runBlocking {
        val fake = FakeAi("ok")
        RedactingAiProvider(fake).generate(AiRequest("s", "a@b.com +91 00000 00000 XX00AB0000 DOB: 01/01/2000 total 450"))
        val sent = fake.last!!.prompt
        listOf("a@b.com", "00000", "XX00AB0000", "2000").forEach { assertFalse("$it in $sent", sent.contains(it)) }
        assertTrue(sent.contains("total 450"))
    }

    private fun respond(id: String, status: Int, body: String, seen: (String, Map<String, String>, String) -> Unit = { _, _, _ -> }) =
        AiProviderRegistry({ url, headers, request -> seen(url, headers, request); HttpResponse(status, body) })
            .let { it.create(id, AiConfig("<API_KEY>", "some-model", it.find(id)!!.defaultBaseUrl))!! }

    @Test fun geminiAdapter() = runBlocking {
        val body = """{"status":"completed","steps":[{"type":"thought"},{"type":"model_output","content":[{"type":"text","text":"hello"}]}]}"""
        val provider = respond("gemini", 200, body) { url, headers, request ->
            assertEquals("https://generativelanguage.googleapis.com/v1beta/interactions", url)
            assertEquals("<API_KEY>", headers["x-goog-api-key"])
            assertTrue(request.contains("\"store\":false"))
        }
        assertEquals("hello", provider.generate(AiRequest("s", "p")))
    }

    @Test fun openAiAdapter() = runBlocking {
        val provider = respond("openai-compatible", 200, """{"choices":[{"message":{"content":"hi"}}]}""") { url, _, _ ->
            assertEquals("https://api.openai.com/v1/chat/completions", url)
        }
        assertEquals("hi", provider.generate(AiRequest("s", "p")))
    }

    @Test fun httpAndParseErrorsBecomeAiException() {
        listOf(401 to "{}", 429 to "", 200 to "not json", 200 to "{}", 200 to "[]").forEach { (status, body) ->
            for (id in listOf("gemini", "openai-compatible")) {
                assertThrows(AiException::class.java) { runBlocking { respond(id, status, body).generate(AiRequest("s", "p")) } }
            }
        }
    }

    @Test fun registryIsOffWithoutKeyOrHttps() {
        val registry = AiProviderRegistry({ _, _, _ -> HttpResponse(200, "") })
        assertNull(registry.create("none", AiConfig("k", "m", "https://x")))
        assertNull(registry.create("gemini", AiConfig("", "m", "https://x")))
        assertNull(registry.create("gemini", AiConfig("k", "m", "http://x")))
    }

    private val documents = listOf(
        SearchableDocument(1, "Car RC", "Car", "RC", "certificate of registration"),
        SearchableDocument(2, "Bike RC", "Bike", "RC", "registration motorcycle"),
        SearchableDocument(3, "Rent Agreement", "House", "Rent Agreement", "landlord tenant"),
        SearchableDocument(4, "Driving Licence", "Identity", "Driving Licence", ""),
    )

    @Test fun localSearch() {
        val search = LocalSearch()
        assertEquals(1L, search.rank("rc of my car", documents).first())
        assertEquals(2L, search.rank("bike rc", documents).first())
        assertEquals(listOf(3L), search.rank("papers for my flat", documents))
        assertEquals(listOf(4L), search.rank("DL", documents))
        assertEquals(emptyList<Long>(), search.rank("zzz", documents))
    }

    @Test fun searchForgivesTypos() {
        val more = documents + SearchableDocument(5, "Bike Insurance", "Bike", "Insurance", "policy") +
            SearchableDocument(6, "Class 10 Marksheet", "Education", "Class 10 Marksheet", "") +
            SearchableDocument(7, "Class 12 Marksheet", "Education", "Class 12 Marksheet", "") +
            SearchableDocument(8, "Aadhaar", "Identity", "Aadhaar", "")
        val search = LocalSearch()
        assertEquals(listOf(5L), search.rank("insurence", more))
        assertEquals(6L, search.rank("10th marksheet", more).first())
        assertEquals(7L, search.rank("12th", more).first())
        assertEquals(listOf(8L), search.rank("adhar", more))
        assertEquals(emptyList<Long>(), search.rank("elephant", more))
    }

    @Test fun aiSearchKeepsOnlyKnownIdsAndSendsNoText() = runBlocking {
        val ai = FakeAi("3, 99, 3")
        assertEquals(listOf(3L), AiSearch { ai }.search("where I live", documents))
        assertFalse(ai.last!!.prompt.contains("landlord"))
    }
}
