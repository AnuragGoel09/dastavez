package com.anurag.dastavez.core

import com.anurag.dastavez.core.classify.*
import com.anurag.dastavez.core.files.*
import com.anurag.dastavez.core.packs.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** All names, documents and numbers here are made up. */
class PacksAndOwnershipTest {
    private val bike = Vehicle("Bike", "XX00AB0001")
    private val car = Vehicle("Car", "XX00CD0002")
    private val profile = OwnerProfile("Test Person", listOf(bike, car))
    private val own = profile.vehicles.associateBy { it.number }

    private fun classify(text: String, name: String = "f.pdf") = runBlocking {
        RuleBasedClassifier().classify(ClassificationInput(text, name, Categories.defaults, ownVehicles = own))!!
    }
    private fun owner(text: String) = OwnerMatcher.check(classify(text), text, profile)

    @Test fun numberDecidesTheVehicleEvenWhenWordsDisagree() {
        val text = "Motor Insurance Policy No 1\nTwo wheeler and scooter cover\nRegistration No XX 00 CD 0002"
        assertEquals("Car", classify(text).category)
        assertEquals("Car Insurance", classify(text).title)
        assertEquals(Ownership.MINE, owner(text))
    }

    @Test fun misreadNumberStillMatches() {
        val found = classify("Pollution Under Control\nXX OO A8 OOO1")
        assertEquals("Bike" to bike.number, found.category to found.vehicleNumber)
    }

    @Test fun otherVehiclesAreNeverMine() {
        assertEquals(Ownership.OTHER_VEHICLE, owner("Pollution Under Control XX00EF0003 Test Person"))
        assertEquals(Ownership.NO_VEHICLE_NUMBER, owner("Pollution Under Control Test Person"))
    }

    @Test fun nameDecidesPersonalPapers() {
        assertEquals(Ownership.MINE, owner("Statement of marks\nName: PERSON, Test"))
        assertEquals(Ownership.NAME_NOT_FOUND, owner("Statement of marks\nName: Someone Else\nTest centre 5\nContact person"))
        val text = "Statement of marks Test"
        assertEquals(Ownership.NAME_NOT_FOUND, OwnerMatcher.check(classify(text), text, OwnerProfile("Test")))
        assertEquals(Ownership.NAME_NOT_FOUND, OwnerMatcher.check(classify(text), text, OwnerProfile("")))
    }

    @Test fun nameMatchingIsForgivingButNotLoose() {
        fun mine(text: String, name: String) =
            OwnerMatcher.check(classify("Statement of marks"), text, OwnerProfile(name)) == Ownership.MINE
        assertTrue(mine("Name of candidate SAMPLE PERSON", "Sample Middle Person"))
        assertTrue(mine("Name: SAMPLE MIDDLE PERSON", "Sample Person"))
        assertTrue(mine("Name: SAMP1E PERSON".replace('1', 'I'), "Sample Person"))
        assertTrue(mine("Name: SAMPLEPERSON", "Sample Person"))
        assertFalse(mine("Name: OTHER PERSON\nFather: SOMEONE PERSON", "Sample Person"))
        assertFalse(mine("SAMPIE PERSAN", "Sample Person"))
        assertFalse(mine("sample paper for each and every person", "Sample Person"))
        assertTrue(OwnerMatcher.needsFullName("Sample"))
        assertFalse(OwnerMatcher.needsFullName("Sample Person"))
    }

    @Test fun vehicleNumbersAreChecked() {
        assertEquals(bike, Vehicle.of("Bike", "xx-00 ab 0001"))
        assertNull(Vehicle.of("Bike", "hello"))
        assertNull(Vehicle.of("Bike", ""))
    }

    @Test fun schoolMarksheets() {
        assertEquals(DocumentKinds.CLASS_10, classify("CBSE Secondary School Examination 2015\nStatement of Marks").type)
        assertEquals(DocumentKinds.CLASS_12, classify("Senior School Certificate Examination 2017\nMarks Statement").type)
        assertEquals(DocumentKinds.MARKSHEET, classify("University Semester 3 Grade Card").type)
        assertEquals(DocumentKinds.CLASS_12, classify("", "12th marksheet.pdf").type)
        assertEquals("CBSE, 2015", DocumentKinds.facts(DocumentKinds.CLASS_10, "CBSE Secondary School Examination, 2015 Roll 1234567"))
        assertEquals("Question Paper", classify("Physics\nTime allowed 3 hours\nAttempt all questions").type)
    }

    private fun doc(id: Long, type: String, number: String? = null, expiry: Long? = null, category: String = "Bike") =
        PackDocument(id, type, category, number, expiry, id)
    private fun fill(vehicle: Vehicle, vararg documents: PackDocument) = Packs.fill(Packs.forVehicle(vehicle), documents.toList(), today = 100)

    private fun type(text: String) = runBlocking {
        RuleBasedClassifier().classify(ClassificationInput(text, "f.pdf", Categories.defaults))?.let { it.category to it.type }
    }

    @Test fun passportReceiptIsNotBikeInsurance() {
        val receipt = """
            Passport Seva - Application Receipt
            Application Reference Number (ARN) 00-0000000000   Appointment Date 01/01/2027
            Accepted proof: Aadhaar, driving licence, policy bond issued by public life insurance corporations,
            birth certificate with registration number, income tax department PAN card
        """.trimIndent()
        assertEquals("Identity" to "Passport Receipt", type(receipt))
    }

    @Test fun onlyRealVehicleInsuranceCounts() {
        assertNull(type("Accepted: insurance policy bond, registration number of birth certificate"))
        assertEquals("Bike" to "Insurance", type("Two Wheeler Insurance Policy\nPolicy No 1\nChassis No X"))
        assertEquals("Bike" to "Insurance", type("Certificate cum policy schedule insured\nEngine Number 1\nOwn damage"))
        assertEquals("Health" to "Health Insurance", type("Health Insurance Policy"))
        assertEquals("Finance" to "Life Insurance", type("Life Insurance\nPolicy No 1\nSum Assured 1"))
        assertEquals("Identity" to "Passport", type("REPUBLIC OF INDIA PASSPORT Date of Expiry 01/01/2030"))
    }

    @Test fun bikeAndCarPacksNeverMix() {
        val all = arrayOf(
            doc(1, "RC", bike.number), doc(2, "RC", car.number, category = "Bike"), doc(3, "Driving Licence"),
            doc(4, "Insurance", car.number), doc(5, "PUC"),
        )
        assertEquals(listOf(3L, 1L, null, null), fill(bike, *all).map { it.document?.id })
        assertEquals(listOf(3L, 2L, 4L, null), fill(car, *all).map { it.document?.id })
    }

    @Test fun packPrefersThePaperStillValid() {
        val puc = fill(bike, doc(1, "PUC", bike.number, 110), doc(2, "PUC", bike.number, 90)).last()
        assertEquals(1L, puc.document?.id)
        assertTrue(puc.expiresSoon)
        assertTrue(fill(bike, doc(2, "PUC", bike.number, 99)).last().expired)
        assertFalse(fill(bike, doc(2, "PUC", bike.number, 500)).last().expiresSoon)
    }

    /** Crashed the home screen in version 0.4. */
    @Test fun papersWithAndWithoutExpiryCanBeCompared() {
        val slots = fill(
            bike, doc(1, "Insurance", bike.number, expiry = null), doc(2, "Insurance", bike.number, expiry = 400),
            doc(3, "Insurance", bike.number, expiry = null), doc(4, "PUC", bike.number, expiry = 50), doc(5, "PUC", bike.number),
        )
        assertEquals(2L, slots[2].document?.id)
        assertEquals(5L, slots[3].document?.id)
    }

    @Test fun likelyFilesAreReadFirst() {
        val old = FileStamp("/a/my_RC.pdf", 1, 1); val new = FileStamp("/a/menu.pdf", 1, 9)
        assertEquals(listOf(old, new), ScanRules.diff(emptyList(), listOf(new, old)).toRead)
    }

    @Test
    fun vehiclesSavedByOlderVersionsStillLoad() {
        assertEquals(Vehicle("Bike", "XX00AB0000"), Vehicle.fromLine("Bike|XX00AB0000"))
        val named = Vehicle("Car", "XX00CD0000", "Family car")
        assertEquals(named, Vehicle.fromLine(named.toLine()))
        assertEquals(null, Vehicle.fromLine(""))
    }

    @Test
    fun aVehicleIsEditedInPlaceAndNeverListedTwice() {
        val bike = Vehicle("Bike", "XX00AB0000")
        val car = Vehicle("Car", "XX00CD0000")
        val profile = OwnerProfile("", listOf(bike, car))
        val fixed = bike.copy(number = "XX00AB0001", name = "My bike")
        assertEquals(listOf(fixed, car), profile.with(fixed, replacing = bike.number)?.vehicles)
        assertEquals(null, profile.with(bike.copy(number = car.number), replacing = bike.number))
        assertEquals(null, profile.with(car))
        assertEquals(listOf(car), profile.without(bike.number).vehicles)
        assertEquals("Bike", bike.label)
    }

    private val classic = bike.copy(name = "Royal Enfield Classic 350")
    private fun named(text: String, own: Map<String, Vehicle> = listOf(classic, car).associateBy { it.number }) = runBlocking {
        RuleBasedClassifier().classify(ClassificationInput(text, "f.pdf", Categories.defaults, ownVehicles = own))
    }
    private fun namedOwner(text: String) = OwnerMatcher.check(named(text)!!, text, OwnerProfile("Test Person", listOf(classic, car)))

    @Test
    fun theBikesNameLinksAnInvoiceWithoutANumber() {
        val invoice = "Tax Invoice\nCLASSIC-350 Halcyon\nChassis No, Engine No"
        assertEquals(bike.number, named(invoice)!!.vehicleNumber)
        // Many people own this model, so it is only saved alone when the user's name is on it too.
        assertEquals(Ownership.ONLY_VEHICLE_NAME, namedOwner(invoice))
        assertEquals(Ownership.MINE, namedOwner("$invoice\nSold to: Test Person"))
        assertEquals("Invoice", named("Tax Invoice\nCrash guard for Classic 350\nTotal 900")!!.type)
    }

    @Test
    fun aNumberAlwaysWinsOverTheName() {
        assertEquals("XX00EF0003", named("Tax Invoice Classic 350 Engine No, XX00EF0003")!!.vehicleNumber)
        val vin = "ABCDE12345FGH6789"
        val own = mapOf(classic.number to classic, vin to classic)
        assertEquals(null, named("Tax Invoice Classic 350 chassis ABCDE12345FGH0000", own)!!.vehicleNumber)
        assertEquals(false, named("Tax Invoice chassis $vin Classic 350", own)!!.byVehicleName)
    }

    @Test
    fun weakVehicleNamesDoNotMatchByAccident() {
        fun has(text: String, name: String) = VehicleNames.appearsIn(text, name)
        assertEquals(false, has("City: Delhi", "City"))
        assertEquals(false, has("City: Delhi, Honda dealer", "My car"))
        assertEquals(false, has("Tyre size R15", "Yamaha R15"))
        assertEquals(true, has("Yamaha R15 V4", "Yamaha R15"))
        assertEquals(false, has("Bank SWIFT code", "Swift"))
        assertEquals(true, has("Maruti Suzuki Swift VXI", "Swift"))
        assertEquals(false, has("Classic 3500", "Classic 350"))
        assertEquals(false, has("Royal Enfield Bullet 350", "Royal Enfield Classic 350"))
        assertEquals(null, VehicleNames.find("Classic 350", "", mapOf("1" to Vehicle("Bike", "1", "Classic 350"), "2" to Vehicle("Bike", "2", "Classic 350"))))
    }

    @Test
    fun theRcStandsInForAMissingPuc() {
        val own = Vehicle("Bike", "XX00AB0000")
        fun paper(id: Long, type: String, expiry: Long?, puc: Long? = null, number: String = own.number) = PackDocument(id, type, "Bike", number, expiry, id, puc)
        fun puc(vararg papers: PackDocument) = Packs.fill(Packs.forVehicle(own), papers.toList(), today = 100).last()
        val rc = paper(1, "RC", 9000, puc = 500)
        assertEquals(500L, puc(rc).document?.expiryEpochDay)
        assertEquals(true, puc(rc).fromRc)
        assertEquals(true, puc(rc.copy(pucUntil = 50)).expired)
        // A real certificate always wins, and another vehicle's RC never counts.
        assertEquals(2L, puc(rc, paper(2, "PUC", 300)).document?.id)
        assertEquals(null, puc(rc.copy(vehicleNumber = "XX00CD0000")).document)
        assertEquals(null, puc(paper(1, "RC", 9000)).document)
    }
}
