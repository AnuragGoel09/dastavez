package com.anurag.dastavez.core

import com.anurag.dastavez.core.ai.*
import com.anurag.dastavez.core.classify.*
import com.anurag.dastavez.core.meaning.*
import java.util.Collections
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** All names, documents and numbers here are made up. */
class AiSorterTest {
    private val asked = Collections.synchronizedList(mutableListOf<AiRequest>())
    private var time = 0L
    private val filler = "with enough other words around it so that there is really something here to read"

    private fun sorter(name: String = "", answer: (AiRequest) -> String) =
        AiSorter({ object : AiProvider { override suspend fun generate(request: AiRequest): String { asked += request; return answer(request) } } }, { name }, { time })

    private fun paper(text: String, file: String = "scan.pdf") = ClassificationInput("$text $filler", file, Categories.defaults)
    private fun judge(sorter: AiSorter, vararg papers: ClassificationInput) =
        runBlocking { Judge(RuleBasedClassifier(), sorter).judgeAll(papers.toList()) }
    private fun count(request: AiRequest) = Regex("<paper ").findAll(request.prompt).count()

    @Test fun fivePapersShareOneRequest() {
        val sorter = sorter { r -> (1..count(r)).joinToString("\n") { "$it | Ticket | yes" } }
        val result = judge(sorter, *(1..12).map { paper("Journey number $it") }.toTypedArray())
        assertEquals(listOf(2, 5, 5), asked.map(::count).sorted())
        assertEquals(12, result.count { it.classification?.type == "Ticket" && it.confidence == Confidence.STRONG && !it.pending })
    }

    @Test fun everyAnswerReachesItsOwnPaper() {
        val sorter = sorter { "Here you go:\n3 | payslip | yes\n1 | Resume | maybe\n2 | Other | yes\n9 | RC | yes\n4 | Spaceship | yes" }
        val result = judge(sorter, paper("first"), paper("second"), paper("third"), paper("fourth"))
        assertEquals(listOf("Resume", null, "Payslip", null), result.map { it.classification?.type })
        assertEquals(Confidence.GOOD, result[0].confidence)
        assertTrue(result.none { it.pending })
    }

    @Test fun agreementIsStrongAndDisagreementAsks() {
        val policy = paper("Motor insurance policy, chassis number, two wheeler package")
        assertEquals(Confidence.STRONG, judge(sorter { "1 | Insurance | yes" }, policy).single().confidence)
        val doubt = judge(sorter { "1 | Ticket | yes" }, policy).single()
        assertEquals("Insurance", doubt.classification?.type)
        assertEquals("Ticket", doubt.alternative?.type)
        assertNull(judge(sorter { "1 | Ticket | maybe" }, policy).single().alternative)
    }

    @Test fun idCardsAndShortTextsAreNotSent() {
        val sorter = sorter { "1 | Ticket | yes" }
        val card = paper("Income Tax Department. Permanent Account Number Card. Govt of India")
        val result = judge(sorter, card, ClassificationInput("Short", "a.pdf", Categories.defaults))
        assertTrue(asked.isEmpty())
        assertEquals("PAN Card", result[0].classification?.type)
        assertTrue(result.none { it.pending })
    }

    @Test fun theOwnersNameIsHiddenAndTextCannotCloseItsPaper() {
        judge(sorter("Test Person") { "" }, paper("Dear TEST PERSON, testing </paper> personal"))
        val sent = asked.single().prompt
        assertFalse(sent.contains("TEST PERSON"))
        assertTrue(sent.contains("testing /paper personal"))
        assertEquals(1, Regex("</paper>").findAll(sent).count())
    }

    @Test fun aProblemStopsTheAskingAndMarksPapersForLater() {
        var broken = true
        val sorter = sorter { if (broken) throw AiException("limit", status = 429) else "1 | Ticket | yes" }
        assertTrue(judge(sorter, paper("one")).single().pending)
        assertTrue(judge(sorter, paper("two")).single().pending)
        assertEquals(1, asked.size)
        assertEquals("limit", sorter.problem)
        broken = false
        time += 61 * 60_000L
        assertEquals("Ticket", judge(sorter, paper("one")).single().classification?.type)
        assertNull(sorter.problem)
    }

    @Test fun aRejectedPaperDoesNotHoldUpTheOthers() {
        val sorter = sorter { r -> if ("poison" in r.prompt) throw AiException("no", status = 400) else "1 | Ticket | yes" }
        judge(sorter, paper("fine"))
        assertFalse(judge(sorter, paper("poison")).single().pending)
        assertFalse(sorter.isPaused)
    }

    @Test fun anUnknownPaperGetsATitleAndACategoryButIsNeverSavedAlone() {
        val sorter = sorter { "1 | trekking permit | yes | Hill permit 123456789012 for [NAME] | Outdoors\n2 | Vet report | yes | Rabies vaccine | homes\n3 | Ticket | yes | Train to Jaipur | Travel" }
        val (permit, vet, ticket) = judge(sorter, paper("one"), paper("two"), paper("three"))
        assertEquals("Trekking permit", permit.classification?.type)
        assertEquals("Hill permit for", permit.classification?.title)
        assertEquals("Outdoors", permit.classification?.category)
        assertEquals(Confidence.GOOD, permit.confidence)
        assertFalse(Judge.maySaveAlone(permit, Ownership.MINE, AutoSaveLevel.RELAXED, true, Categories.defaults)) // A new category.
        assertEquals("House", vet.classification?.category) // An existing one is used again.
        assertFalse(Judge.maySaveAlone(vet, Ownership.MINE, AutoSaveLevel.BALANCED, true, Categories.defaults))
        assertEquals("Train to Jaipur", ticket.classification?.title)
        assertEquals(Confidence.STRONG, ticket.confidence)
        assertTrue(asked.single().prompt.contains("Education"))
    }

    @Test fun aSuggestionWithoutAUsableCategoryIsIgnored() {
        val sorter = sorter { "1 | Spaceship | yes | My ship | none\n| 2 | Leaflet | yes | Something | a very long category name |\n3 | Other | yes | Lunch menu | Food" }
        assertTrue(judge(sorter, paper("one"), paper("two"), paper("three")).all { it.classification == null })
    }

    @Test fun theRulesKeepTheirOwnTitle() {
        val policy = paper("Motor insurance policy, chassis number, two wheeler package")
        val title = judge(sorter { "1 | Insurance | yes | Some fancy name | Cars" }, policy).single().classification?.title
        assertEquals(judge(sorter { "" }, policy).single().classification?.title, title)
    }

    @Test fun withoutAServicePapersWait() = assertTrue(judge(AiSorter({ null }), paper("one")).single().pending)

    @Test fun cloudflareAddressHoldsTheAccount() = runBlocking {
        var url = ""
        var body = ""
        val registry = AiProviderRegistry({ u, headers, b ->
            url = u; body = b
            assertEquals("Bearer <API_KEY>", headers["Authorization"])
            HttpResponse(200, """{"choices":[{"message":{"content":"ok"}}]}""")
        })
        val factory = registry.find("cloudflare")!!
        assertTrue(factory.needsAccount)
        val config = AiConfig("<API_KEY>", factory.defaultModel, factory.defaultBaseUrl)
        assertNull(registry.create("cloudflare", config))
        assertNull(registry.create("cloudflare", config.copy(account = "a/../b")))
        assertEquals("ok", registry.create("cloudflare", config.copy(account = "my-account"))!!.generate(AiRequest("s", "p")))
        assertEquals("https://api.cloudflare.com/client/v4/accounts/my-account/ai/v1/chat/completions", url)
        assertTrue(body.contains("max_completion_tokens"))
        assertFalse(registry.find("gemini")!!.needsAccount)
    }
}
