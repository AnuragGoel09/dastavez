package com.anurag.dastavez.core

import com.anurag.dastavez.core.backup.*
import com.anurag.dastavez.core.classify.*
import com.anurag.dastavez.core.files.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** All documents and numbers here are made up. */
class FilesAndRulesTest {
    private fun classify(text: String, name: String = "file.pdf", existing: List<String> = Categories.defaults, vehicles: Map<String, String> = emptyMap()) =
        runBlocking { ClassifierChain(listOf(RuleBasedClassifier())).classify(ClassificationInput(text, name, existing, vehicles)).classification }

    private fun check(text: String, category: String, type: String) {
        val found = classify(text)
        assertEquals(text, category to type, found?.category to found?.type)
    }

    @Test fun vehicleInvoiceGoesToBikeNotVehicle() {
        val plain = classify("TAX INVOICE\nVehicle sale\nChassis No: ABC\nEx-Showroom price 90000\nInsurance 6000\nRegistration certificate charges 500")!!
        assertEquals("Bike", plain.category)
        assertEquals("Bike Invoice", plain.title)
        check("Tax Invoice Royal Enfield Classic 350 Engine No 1", "Bike", "Invoice")
        check("Tax Invoice Maruti Swift Engine No 1", "Car", "Invoice")
        assertEquals("Bike", classify("Retail invoice, 124.8 cc, chassis", existing = listOf("Car", "Bike"))!!.category)
    }

    @Test fun vehicleIsNeverCreatedNextToBikeOrCar() {
        assertEquals("Bike", CategoryMatcher.reuseOrCreate("Vehicle", listOf("Education", "Bike")))
        assertEquals("Car", CategoryMatcher.reuseOrCreate("Vehicles", listOf("Car")))
    }

    @Test fun chassisNumberLinksPapers() {
        val vin = "XXX00TEST00000001"
        assertEquals(listOf(vin), VehicleIds.all("Chassis: $vin"))
        assertEquals("Car", classify("Invoice, chassis $vin", vehicles = mapOf(vin to "Car"))!!.category)
    }

    @Test fun fixedRules() {
        check("Service Invoice\nVehicle: Activa\nLabour charges", "Bike", "Service Bill")
        check("Salary Slip for March", "Work", "Payslip")
        check("INDIAN INCOME TAX RETURN ACKNOWLEDGEMENT Permanent Account Number Income Tax Department", "Finance", "Income Tax Return")
        check("Income Tax Department\nPermanent Account Number Card", "Identity", "PAN Card")
        check("Bank statement\nAadhaar linked", "Finance", "Bank Statement")
        check("Statement of Marks\nUniversity", "Education", "Marksheet")
        check("Electricity Bill\nUnits consumed 90", "Bills", "Electricity Bill")
        check("Boarding Pass PNR", "Travel", "Ticket")
        check("Government of India Aadhaar DOB", "Identity", "Aadhaar")
        check("Rental Agreement\nTenant Aadhaar DOB", "House", "Rent Agreement")
        check("Curriculum Vitae\nEducation: Bachelor of Technology, some university", "Work", "Resume")
        assertNull(classify("Paneer tikka 250, Dal makhani 200", "menu.pdf"))
    }

    @Test fun fileNameHelpsWhenTextIsEmpty() {
        assertEquals("Bike RC", classify("", "my_RC.pdf")!!.title)
        assertEquals("Car", classify("", "car-insurance-2027.pdf")!!.category)
        assertEquals("Driving Licence", classify("", "DL.jpg")!!.title)
        assertNull(classify("", "march-panel.pdf"))
    }

    @Test fun readsWordAndExcel() {
        fun zip(name: String, xml: String) = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { it.putNextEntry(ZipEntry("other")); it.putNextEntry(ZipEntry(name)); it.write(xml.toByteArray()) }
        }.toByteArray().inputStream()
        val word = zip("word/document.xml", "<w:p><w:r><w:t>Rental</w:t><w:tab/><w:t xml:space=\"preserve\">Agreement &amp; terms</w:t></w:r></w:p><w:p><w:t>Two</w:t></w:p>")
        assertEquals("Rental Agreement & terms\nTwo", OfficeText.read(word, "docx"))
        assertEquals("A\nB", OfficeText.read(zip("xl/sharedStrings.xml", "<sst><si><t>A</t></si><si><t>B</t></si></sst>"), "xlsx"))
        assertEquals("", OfficeText.read("not a zip".byteInputStream(), "docx"))
    }

    @Test fun scanRules() {
        assertTrue(ScanRules.accepts("RC.PDF", 10, false))
        assertFalse(ScanRules.accepts("a.jpg", 10, false))
        assertTrue(ScanRules.accepts("a.jpg", 10, true))
        assertFalse(ScanRules.accepts(".trashed-1.pdf", 10, true))
        assertFalse(ScanRules.accepts("a.pdf", 0, true))
        assertFalse(ScanRules.shouldEnter("Android/data"))
        assertFalse(ScanRules.shouldEnter("DCIM/.thumbnails"))
        assertTrue(ScanRules.shouldEnter("Android/media/com.whatsapp"))
        val a = FileStamp("a", 1, 1); val b = FileStamp("b", 1, 1); val c = FileStamp("c", 1, 5)
        val diff = ScanRules.diff(listOf(a, b), listOf(a.copy(size = 2), c))
        assertEquals(listOf("c", "a"), diff.toRead.map { it.path })
        assertEquals(listOf("b"), diff.gone)
        assertTrue(ScanRules.diff(listOf(a), listOf(a)).toRead.isEmpty())
    }

    private val file = kotlin.random.Random(1).nextBytes(200_000)
    private fun document(name: String) = BackupDocument(name, "Título \"x\"", "Bike", "RC", "application/pdf", "h", "line\ntext", null, 20000L, true, 5L)
    private fun backup() = ByteArrayOutputStream().also {
        BackupArchive.write(it, "correct".toCharArray(), listOf(document("a.pdf"), document("b.pdf"))) { file.inputStream() }
    }.toByteArray()

    @Test fun backupRoundTrip() {
        val restored = mutableMapOf<BackupDocument, ByteArrayOutputStream>()
        BackupArchive.read(ByteArrayInputStream(backup()), "correct".toCharArray()) { d ->
            if (d.fileName == "a.pdf") null else ByteArrayOutputStream().also { restored[d] = it }
        }
        assertEquals(setOf(document("b.pdf")), restored.keys)
        assertArrayEquals(file, restored.values.single().toByteArray())
    }

    @Test fun backupRejectsWrongPasswordAndDamage() {
        val good = backup()
        fun fails(bytes: ByteArray, password: String = "correct") = assertThrows(IOException::class.java) {
            BackupArchive.read(bytes.inputStream(), password.toCharArray()) { ByteArrayOutputStream() }
        }
        assertTrue(fails(good, "wrong").message!!.contains("password"))
        fails(good.copyOf(good.size - 1))
        fails(good.copyOf(70_000))
        fails(good.copyOf().also { it[good.size - 3] = (it[good.size - 3] + 1).toByte() })
        fails("something else".toByteArray())
        assertFalse(String(good, Charsets.ISO_8859_1).contains("manifest"))
    }

    private val proofs = "Carry one in original: Voter Identity Card / Passport / PAN Card / Driving License / Aadhaar issued by Government of India"

    @Test fun trainTicketIsNotADrivingLicence() {
        check("Electronic Reservation Slip (ERS)\nPNR 0000000000 Train No 00000\nPassenger Details, Coach, Berth\n$proofs", "Travel", "Ticket")
        check("e-Ticket\nPassenger: Test Person\nValid ID: Driving Licence", "Travel", "Ticket")
        check("Boarding Pass\nSeat 1A\nPassport checked", "Travel", "Ticket")
    }

    @Test fun formsThatListIdProofsAreNotIdCards() {
        assertEquals(null, classify("Hotel booking confirmation. $proofs"))
        assertEquals(null, classify("Please bring your driving licence to the venue"))
        check("Admit Card\nExam centre\n$proofs", "Education", "Admit Card")
    }

    @Test fun realLicencesAreStillRecognized() {
        check("DRIVING LICENCE\nDL No XX00 00000000000\nName Test Person", "Identity", "Driving Licence")
        check("Indian Union Driving Licence XX00 00000000000", "Identity", "Driving Licence")
        check("Driving License Validity (NT) 01-01-2040", "Identity", "Driving Licence")
    }

    private val policy = """
        Certificate of Insurance cum Policy Schedule, Two Wheeler Package Policy
        Previous policy: Jan 15, 2029 to Jan 14, 2030
        Period of Insurance - Own Damage Jan 15, 2030 to Jan 14, 2031
        Period of Insurance - Third Party Jan 15, 2030 14:26 to
        Midnight of Jan 14, 2035
        From Jan 15, 2031 To Jan 14, 2032
        Make HONDA MOTORCYCLE Model CB350RS DLX Engine No. Chassis No.
        The insured holds a valid Pollution Under Control (PUC) Certificate and a driving license.
    """

    @Test fun aPolicyThatMentionsPollutionIsStillInsurance() {
        check(policy, "Bike", "Insurance")
        check("Pollution Under Control Certificate\nEmission test, Two Wheeler", "Bike", "PUC")
    }

    @Test fun insuranceEndsWithItsFirstCover() {
        fun end(text: String) = ExpiryExtractor.endOfPeriod(text)?.toString()
        assertEquals("2031-01-14", classify(policy)!!.expiry.toString())
        assertEquals("2031-01-14", end("15/01/2030 00:00 hrs to 14/01/2031 23:59 hrs"))
        assertEquals("2031-01-14", end("From 15-Jan-2030 to midnight of 14-Jan-2031"))
        assertEquals("2031-01-14", end("15 January 2030 till 14 January 2031"))
        assertEquals(null, end("Issued on 15/01/2030"))
    }

    @Test fun aNewBikeCanBeAddedByItsChassisNumber() {
        val vin = "ABCDE12345FGH6789"
        assertEquals(vin, Vehicle.of("Bike", vin)?.number)
        assertEquals(null, Vehicle.of("Bike", "NEW"))
        assertTrue(VehicleNames.appearsIn("HONDA MOTORCYCLE / CB350RS DLX", "CB350"))
        assertTrue(VehicleNames.appearsIn("HONDA MOTORCYCLE / CB350RS DLX", "Honda CB350RS"))
    }

    @Test fun pucCanAlsoBeTheCollegeCourse() {
        assertEquals("Education", classify("", "PUC marksheet.pdf")!!.category)
        assertEquals("Class 12 Marksheet", classify("", "2nd PUC.pdf")!!.type)
        assertEquals("Class 12 Marksheet", classify("Department of Pre-University Education, Statement of Marks, Second Year PUC")!!.type)
        assertEquals("PUC", classify("", "PUC.pdf")!!.type)
        assertEquals("PUC", classify("", "bike puc 2030.pdf")!!.type)
    }

    private val rc = """
        Registration Certificate of Vehicle
        Registration Number : XX00AB0000 Vehicle Class : M-Cycle/Scooter
        Fuel Type : PETROL Chasis Number : ABCDE12345FGH6789 Engine Number : AB12E3456789
        Owner Name : TEST PERSON
        Insurance Company : EXAMPLE Policy Number : 123/456 Valid upto : 14-Dec-2031
        PUC Certificate Certificate Number : Valid upto : 16-Dec-2030
        Fitness Certificate Valid upto : 16-Dec-2044
    """

    @Test fun anRcThatNamesItsInsurerIsStillAnRc() {
        check(rc, "Bike", "RC")
        assertEquals("2044-12-16", classify(rc)!!.expiry.toString())
        check(rc.replace("Registration Certificate of Vehicle", "Form 23A"), "Bike", "RC")
        check(policy + " Seating as per Registration Certificate. Owner name, cubic capacity", "Bike", "Insurance")
    }

    @Test fun digiLockerNamesAreExact() {
        assertEquals("RC", classify("", "in.gov.transport-RVCER-XX00AB0000.pdf")!!.type)
        assertEquals("Driving Licence", classify("", "in.gov.transport-DRVLC-XX00.pdf")!!.type)
    }

    @Test fun anExpiryDateOnTheNextLineIsFound() {
        assertEquals("2040-03-08", ExpiryExtractor.find("Date of Expiry :\n\n08-03-2040").toString())
    }

    @Test fun anRcDoesNotTakeTheDateOfItsInsurance() {
        val wide = rc.replace(" : ", " ".repeat(40) + ": ")
        assertEquals("2044-12-16", classify(wide)!!.expiry.toString())
        assertEquals(null, classify(rc.replace("Fitness Certificate Valid upto : 16-Dec-2044", ""))!!.expiry)
    }

    @Test fun thePucDateIsReadFromAnRc() {
        assertEquals("2030-12-16", ExpiryExtractor.pucOnRc(rc).toString())
        assertEquals(null, ExpiryExtractor.pucOnRc("PUCC No NA Fitness valid upto 16-Dec-2044"))
        assertEquals(null, ExpiryExtractor.pucOnRc("Insurance Valid upto : 14-Dec-2031"))
    }
}
