package com.anurag.dastavez.core

import com.anurag.dastavez.core.search.Age
import com.anurag.dastavez.core.search.FileKind
import com.anurag.dastavez.core.search.FileSearch
import com.anurag.dastavez.core.search.FoundItem
import com.anurag.dastavez.core.search.Lookalikes
import com.anurag.dastavez.core.search.SearchFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileSearchTest {
    private val day = 86_400_000L
    private val now = 1000 * day
    private fun item(path: String, title: String = "", category: String = "", daysOld: Int = 1, mine: Boolean = false) =
        FoundItem("/sdcard/$path", title, category, title, modified = now - daysOld * day, isMine = mine)

    private val rc = item("Download/scan1.pdf", "RC", "Bike")
    private val invoice = item("Download/BikeInvoice2030.pdf", daysOld = 400)
    private val photo = item("DCIM/IMG_1.jpg", daysOld = 20)
    private val search = item("Download/research.docx")
    private val all = listOf(rc, invoice, photo, search)

    private fun find(query: String, filter: SearchFilter = SearchFilter(), inText: Map<String, Set<String>> = emptyMap()) =
        FileSearch.find(query, all, filter, inText, now)

    @Test fun findsByNameTitleCategoryAndFolder() {
        assertEquals(listOf(invoice.path), find("invoice"))
        assertEquals(listOf(rc.path), find("my rc"))
        assertEquals(listOf(rc.path), find("registration"))
        assertEquals(listOf(photo.path), find("dcim"))
        assertEquals(listOf(invoice.path), find("invoise"))
        assertEquals(setOf(rc.path, invoice.path), find("bike").toSet())
    }

    @Test fun shortWordsMustStandAlone() {
        val joined = item("Download/BikeRC2030.pdf")
        val march = item("Download/March.pdf")
        assertEquals(listOf(joined.path), FileSearch.find("rc", listOf(joined, march), SearchFilter(), emptyMap(), now))
    }

    @Test fun everyWordMustFit() {
        assertEquals(emptyList<String>(), find("bike landlord"))
        assertEquals(listOf(invoice.path), find("bike dealer", inText = mapOf("dealer" to setOf(invoice.path, photo.path))))
        assertEquals(emptyList<String>(), find("the my"))
    }

    @Test fun filtersWorkAloneAndWithWords() {
        assertEquals(listOf(photo.path), find("", SearchFilter(kind = FileKind.PHOTO)))
        assertEquals(listOf(invoice.path), find("", SearchFilter(age = Age.OLDER)))
        assertEquals(listOf(rc.path), find("bike", SearchFilter(category = "Bike")))
        assertEquals(3, find("", SearchFilter(category = FileSearch.NOT_SORTED)).size)
        assertEquals(listOf(rc.path, search.path), find("", SearchFilter(folder = "Download", age = Age.WEEK)))
        assertEquals(4, find("").size)
        assertEquals(listOf(rc.path), find("", SearchFilter(type = "RC")))
        val unclear = FoundItem("/a.pdf", "Bike Insurance", "Bike", "Insurance", alternative = "RC")
        assertTrue(FileSearch.fits(unclear, SearchFilter(type = "RC"), now))
        assertEquals(emptyList<String>(), find("", SearchFilter(onlyMine = true)))
        assertTrue(Age.WEEK.includes(now + day, now))
    }

    @Test fun alikeNamesFormOneGroup() {
        val invoices = listOf("Invoice_2030-01 (2).pdf", "invoice 2030-02.pdf", "INVOICE-Mar-2030.pdf").map { item("Download/$it") }
        val group = Lookalikes.group(invoices + all).first()
        assertEquals("Named “invoice”", group.title)
        assertEquals(invoices.map { it.path }.toSet(), group.paths.toSet())
    }

    @Test fun plainNamesAreNotTakenForAlike() {
        val files = (1..5).map { item("Download/DOC-2030010$it-WA000$it.pdf") }
        assertEquals(emptyList<Any>(), Lookalikes.group(files))
        assertEquals("In the folder Sent", Lookalikes.group((1..6).map { item("Sent/DOC-$it.pdf") }).single().title)
    }

    @Test fun papersOfTheUserAreNeverOfferedForClearing() {
        val files = (1..4).map { item("Download/resume $it.pdf", "Resume", "Work", mine = it == 1) }
        val group = Lookalikes.group(files).single()
        assertEquals(3, group.paths.size)
        assertTrue(files[0].path !in group.paths)
    }

    @Test fun everyFileIsInOneGroupOnly() {
        val files = (1..4).map { item("Books/chapter $it.pdf", "Question Paper", "Education") } + (1..7).map { item("Books/$it.pdf") }
        val paths = Lookalikes.group(files).flatMap { it.paths }
        assertEquals(paths.size, paths.toSet().size)
        assertEquals(11, paths.size)
    }
}
