package com.anurag.dastavez.core.classify

import java.time.DateTimeException
import java.time.LocalDate

/** The fixed set of categories the rules use. AI and the user may add others. */
object Categories {
    const val BIKE = VehicleKind.BIKE
    const val CAR = VehicleKind.CAR
    const val HOUSE = "House"
    const val EDUCATION = "Education"
    const val IDENTITY = "Identity"
    const val WORK = "Work"
    const val FINANCE = "Finance"
    const val BILLS = "Bills"
    const val HEALTH = "Health"
    const val TRAVEL = "Travel"

    /** Always offered, even before a document uses them. */
    val defaults = listOf(BIKE, HOUSE, EDUCATION, IDENTITY)
}

/** Free, offline and private. Handles documents with a predictable format. */
class RuleBasedClassifier : DocumentClassifier {

    private class Rule(
        val type: String,
        /** Null means the category depends on the vehicle. */
        val category: String?,
        vararg patterns: String,
        val isIdentity: Boolean = false,
    ) {
        private val regexes = patterns.map { Regex(it, RegexOption.IGNORE_CASE) }
        fun matches(text: String) = regexes.all { it.containsMatchIn(text) }
    }

    // Order matters: specific documents come before general ones.
    private val textRules = listOf(
        // Tickets print every accepted ID proof, so they come before the ID cards. A statement that lists a ticket has no seat.
        Rule("Ticket", Categories.TRAVEL, "\\bpnr\\b|boarding pass|e-?ticket|electronic reservation slip", "passenger|berth|coach|boarding|\\bseat\\b"),
        // Forms and receipts list other papers as accepted proof, so they are checked before those papers.
        Rule("Passport Receipt", Categories.IDENTITY, "passport", "passport seva|application (ref|receipt)|appointment|\\barn\\b|acknowledge?ment|receipt", "application|appointment|receipt", isIdentity = true),
        // An RC names its insurer, policy and PUC, so it comes before those. A policy names the RC too, but it says itself what it is.
        Rule(
            "RC", null,
            "\\A(?![\\s\\S]*(certificate of insurance|policy schedule|period of insurance|tax invoice))" +
                "([\\s\\S]{0,500}(registration certificate|certificate of registration)|[\\s\\S]*(registered owner|owner('s)? name|name of (the )?(registered )?owner))",
            "chass?is|engine", "fuel|unladen|cubic capacity|registering authority|vehicle class", isIdentity = true,
        ),
        // "Registration number" alone is not enough here: many papers that are not about vehicles have one.
        Rule("Insurance", null, "insur", "policy", "chass?is|engine (no|number)|motor insurance|vehicle insurance|two[ -]?wheeler|private car|own damage|third party (liability|premium)"),
        // Insurance policies and service bills also mention this certificate, so it must be the title or come with test results.
        Rule("PUC", null, "pollution under control", "\\A[\\s\\S]{0,600}pollution under control|emission|\\bhc\\b|smoke|\\bpucc\\b|carbon monoxide|puc(c)? ?(no|number|code)|certificate (no|number|sl)|\\bco\\b"),
        Rule("Service Bill", null, "job ?card|service (invoice|bill|history)|labou?r charges", "vehicle|chassis|odometer|\\bkms?\\b"),
        Rule("Invoice", null, "invoice|bill of sale|cash memo|quotation", "chassis|engine no|frame no|ex[ -]?showroom|vehicle"),
        Rule("RC", null, "registration certificate|certificate of registration", "chassis|engine|vehicle|maker", isIdentity = true),
        Rule("Rent Agreement", Categories.HOUSE, "rent(al)? agreement|lease (agreement|deed)|leave and licen[cs]e"),
        Rule("Rent Receipt", Categories.HOUSE, "rent receipt"),
        Rule("Payslip", Categories.WORK, "pay ?slip|salary slip"),
        Rule("Offer Letter", Categories.WORK, "offer letter|letter of offer|offer of employment|appointment letter"),
        Rule("Experience Letter", Categories.WORK, "experience (letter|certificate)|relieving letter"),
        Rule("Income Tax Return", Categories.FINANCE, "income tax return|\\bitr-?v\\b"),
        Rule("Form 16", Categories.FINANCE, "form no\\.? ?16|form 16"),
        Rule("Bank Statement", Categories.FINANCE, "statement of account|account statement|bank statement"),
        Rule("Marksheet", Categories.EDUCATION, "mark ?sheet|statement of marks|grade (card|sheet)|marks statement"),
        Rule("Degree Certificate", Categories.EDUCATION, "university|institute|college", "degree of|bachelor of|master of", "conferred|awarded|hereby|certif"),
        Rule("Question Paper", Categories.EDUCATION, "question paper|time allowed|(attempt|answer) (any|all)", "marks|section|questions"),
        Rule("Admit Card", Categories.EDUCATION, "admit card|hall ticket"),
        Rule(
            "Driving Licence", Categories.IDENTITY, "driving licen[cs]e",
            // The words alone are on many forms. A real licence also has a number, vehicle classes or its issuer.
            "\\b[A-Z]{2}[ -]?\\d{2}[ /-]?\\d{11}\\b|\\b(dl|licen[cs]e) ?(no|number)\\b|\\bcov\\b|class(es)? of vehicle|\\blmv\\b|\\bmcwo?g\\b|" +
                "authori[sz]ed to drive|licen[cs]ing authority|union of india|valid(ity)? ?\\(?(nt|tr)\\b",
            isIdentity = true,
        ),
        Rule("Passport", Categories.IDENTITY, "republic of india", "passport", isIdentity = true),
        Rule("Voter ID", Categories.IDENTITY, "election commission", isIdentity = true),
        Rule("PAN Card", Categories.IDENTITY, "permanent account number", "income tax department", isIdentity = true),
        Rule("Aadhaar", Categories.IDENTITY, "aadha+r|unique identification", "unique identification|uidai|government of india|date of birth|\\bdob\\b|year of birth", isIdentity = true),
        Rule("Health Insurance", Categories.HEALTH, "health", "insur", "policy"),
        Rule("Life Insurance", Categories.FINANCE, "life insurance", "sum assured|policy (no|number)"),
        Rule("Medical Record", Categories.HEALTH, "prescription|discharge summary|lab(oratory)? report|patient name"),
        Rule("Ticket", Categories.TRAVEL, "boarding pass|e-?ticket|\\bpnr\\b"),
        Rule("Electricity Bill", Categories.BILLS, "electricity", "bill|units consumed|consumer (no|number)"),
        Rule("Phone or Internet Bill", Categories.BILLS, "broadband|postpaid|fib(er|re)net", "bill|invoice"),
        Rule("Resume", Categories.WORK, "curriculum vitae|\\bresume\\b|work experience|professional experience", "education|skills"),
    )

    // Used when the text says nothing useful, for example a blurry scan named "RC.pdf".
    private val nameRules = listOf(
        // In Karnataka, PUC is also the Pre-University Course (class 11 and 12).
        Rule("Marksheet", Categories.EDUCATION, word("puc|pre university"), word("marks?|mark ?sheets?|results?|1st|2nd|ii?|first|second|year|college|board|sslc|1 ?puc|2 ?puc")),
        Rule("PUC", null, word("puc|pollution")),
        Rule("RC", null, word("rc|registration certificate"), isIdentity = true),
        Rule("Insurance", null, word("insurance"), word("bike|car|vehicle|scooter|two wheeler")),
        Rule("Invoice", null, word("invoice|bill"), word("bike|car|vehicle|scooter")),
        Rule("Driving Licence", Categories.IDENTITY, word("dl|driving licen[cs]e|licen[cs]e"), isIdentity = true),
        Rule("Aadhaar", Categories.IDENTITY, word("aa?dha+r( card)?"), isIdentity = true),
        Rule("PAN Card", Categories.IDENTITY, word("pan( card)?|pancard"), isIdentity = true),
        Rule("Passport", Categories.IDENTITY, word("passport"), isIdentity = true),
        Rule("Marksheet", Categories.EDUCATION, word("mark ?sheets?|(10|12)th( mark ?sheet)?")),
        Rule("Degree Certificate", Categories.EDUCATION, word("degree|diploma")),
        Rule("Rent Agreement", Categories.HOUSE, word("rent(al)?( agreement)?|lease")),
        Rule("Resume", Categories.WORK, word("resume|cv")),
        Rule("Offer Letter", Categories.WORK, word("offer letter")),
        Rule("Payslip", Categories.WORK, word("pay ?slip|salary slip")),
    )

    override suspend fun classify(input: ClassificationInput): Classification? {
        val name = readableName(input)
        val listsProofs = listsAcceptedProofs(input.text)
        val rule = digiLockerRule(name) ?: textRules.firstOrNull { !(listsProofs && it.type in idCards) && it.matches(input.text) }
            ?: accessoryInvoice(input, name)
            ?: nameRules.firstOrNull { it.matches(name) }
            ?: return null
        return describe(rule.type, input, Classification.Source.RULES)
    }

    /** DigiLocker puts an exact code in the file name, such as in.gov.transport-RVCER. Nothing is more certain than that. */
    private fun digiLockerRule(name: String): Rule? {
        val type = digiLockerCodes.entries.firstOrNull { Regex("(?<![a-z])${it.key}(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(name) }?.value
        return textRules.firstOrNull { it.type == type }
    }

    /** An ID card names itself. A paper that names three or more kinds is a form or ticket that says which ones it accepts. */
    private fun listsAcceptedProofs(text: String): Boolean = proofs.count { it.containsMatchIn(text) } >= 3

    /** A bill for a crash guard names the bike, but has no engine or chassis number. */
    private fun accessoryInvoice(input: ClassificationInput, name: String): Rule? =
        if (bill.containsMatchIn(input.text) && VehicleNames.find(input.text, name, input.ownVehicles) != null) textRules.first { it.type == "Invoice" } else null

    /** Fills in title, category, dates and vehicle for a type, however that type was decided. Null for unknown types. */
    fun describe(type: String, input: ClassificationInput, source: Classification.Source): Classification? {
        val base = if (type == DocumentKinds.CLASS_10 || type == DocumentKinds.CLASS_12) DocumentKinds.MARKSHEET else type
        val rule = textRules.firstOrNull { it.type == base } ?: return null
        val name = readableName(input)
        val isVehicle = rule.category == null
        val byNumber = if (isVehicle) input.ownVehicles.entries.firstOrNull { VehicleIds.appearsIn(input.text, it.key) }?.value else null
        val byName = if (isVehicle && byNumber == null) VehicleNames.find(input.text, name, input.ownVehicles) else null
        val own = byNumber ?: byName
        val category = rule.category ?: own?.kind ?: vehicleCategory(input, name)
        val refined = DocumentKinds.refine(type, input.text + " " + name)
        return Classification(
            title = if (isVehicle) "$category $refined" else refined,
            category = category,
            type = refined,
            expiry = expiryOf(rule.type, input.text),
            vehicleNumber = if (isVehicle) own?.number ?: VehicleIds.registration(input.text) else null,
            isIdentity = rule.isIdentity,
            source = source,
            byVehicleName = byName != null,
        )
    }

    private fun expiryOf(type: String, text: String): LocalDate? = when (type) {
        "Insurance", "Health Insurance" -> ExpiryExtractor.endOfPeriod(text) ?: ExpiryExtractor.find(text)
        "RC" -> ExpiryExtractor.find(otherValidity.replace(text, " ")) // Not the dates of the insurance and PUC that it lists.
        in withExpiry -> ExpiryExtractor.find(text)
        else -> null
    }

    private fun readableName(input: ClassificationInput) =
        input.fileName.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** Known vehicle first, then words in the document, then the vehicle category already in use. */
    private fun vehicleCategory(input: ClassificationInput, name: String): String =
        VehicleIds.all(input.text).firstNotNullOfOrNull { input.vehicleCategories[it] }
            ?: VehicleKind.of(input.text)
            ?: Regex("\\b(bike|scooter|car)\\b", RegexOption.IGNORE_CASE).find(name)
                ?.let { if (it.value.equals("car", true)) VehicleKind.CAR else VehicleKind.BIKE }
            ?: CategoryMatcher.reuseOrCreate(VehicleKind.UNKNOWN, input.existingCategories)

    companion object {
        /** Raise this whenever the rules change, so files that were not recognized before are checked again. */
        const val VERSION = 9

        private val otherValidity = Regex(
            "(insurance|\\bpucc?\\b)((?!fitness|tax up|regn?\\.? validity)[\\s\\S]){0,400}?valid(ity)?\\s*up\\s*to[^\\d]{0,80}\\d{1,2}[-/. ]\\w{2,9}[-/. ]\\d{4}",
            RegexOption.IGNORE_CASE,
        )
        private val digiLockerCodes = mapOf("rvcer" to "RC", "drvlc" to "Driving Licence", "pancr" to "PAN Card")

        /** Cards that other papers often mention as accepted proof. */
        val idCards = setOf("Driving Licence", "Passport", "Voter ID", "PAN Card", "Aadhaar")
        private val proofs = listOf("aadha+r", "\\bpan\\b|permanent account number", "passport", "voter|election commission", "driving licen[cs]e")
            .map { Regex(it, RegexOption.IGNORE_CASE) }

        val vehicleTypes = setOf("PUC", "Insurance", "Service Bill", "Invoice", "RC")
        private val withExpiry = setOf("PUC", "Insurance", "RC", "Driving Licence", "Passport", "Health Insurance", "Rent Agreement")
        private val bill = Regex("invoice|bill of supply|cash memo|bill no", RegexOption.IGNORE_CASE)
        private fun word(pattern: String) = "(^| )($pattern)( |$)"
    }
}

/** Finds a date that follows an expiry phrase. Day comes first, as in Indian documents. */
object ExpiryExtractor {
    private const val PHRASE =
        "valid(?:ity)?\\s*(?:up\\s*to|upto|till|until|to)|expiry(?:\\s*date)?|expires(?:\\s*on)?|date of expiry|regn?\\.?\\s*validity"
    private val numeric = Regex("(?:$PHRASE)[^\\d]{0,20}(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})", RegexOption.IGNORE_CASE)
    private val named = Regex("(?:$PHRASE)[^\\d]{0,20}(\\d{1,2})[-/. ]([a-z]{3})[a-z]*[-/. ,]+(\\d{4})", RegexOption.IGNORE_CASE)
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private val pucPart = Regex("\\bpucc?\\b((?!fitness|insurance|tax up|regn?\\.? validity)[\\s\\S]){0,400}?valid(ity)?\\s*(up\\s*to|until|till)[^\\d]{0,80}[\\w./ -]{8,14}", RegexOption.IGNORE_CASE)

    /** An RC also lists until when the vehicle's PUC is valid. A new vehicle has no other proof of it. */
    fun pucOnRc(text: String): LocalDate? = pucPart.find(text)?.let { find(it.value) }

    fun find(paper: String): LocalDate? {
        val text = paper.replace(Regex("\\s+"), " ") // Tables leave wide gaps between a label and its date.
        val dates = numeric.findAll(text).mapNotNull { date(it, it.groupValues[2].toInt()) } +
            named.findAll(text).mapNotNull { date(it, months.indexOf(it.groupValues[2].lowercase()) + 1) }
        return dates.maxOrNull()
    }

    private const val DAY = "(?:\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{4}|\\d{1,2}[-/. ]?[a-z]{3,9}[-/., ]{1,2}\\d{4}|[a-z]{3,9}\\.? \\d{1,2},? ?\\d{4})"
    private const val TIME = "(?:\\(?\\d{1,2}[:.]\\d{2}(?:[:.]\\d{2})?\\)?\\s*(?:hrs?\\.?|hours|am|pm)?)?"
    private val period = Regex("($DAY)[\\s,]*$TIME\\s*(?:to|till|until|up ?to|-|–)\\s*(?:the )?(?:midnight (?:of|on) )?$TIME\\s*(?:on |of )?($DAY)", RegexOption.IGNORE_CASE)

    /**
     * Policies say "15 Jan 2030 to 14 Jan 2031" instead of "valid till". One policy can hold several covers and also name
     * the previous policy, so the period that starts on the most frequent, latest day counts. The first cover to end decides,
     * because a reminder that is early does no harm.
     */
    fun endOfPeriod(text: String): LocalDate? {
        val periods = period.findAll(text).mapNotNull { match ->
            val start = day(match.groupValues[1])
            val end = day(match.groupValues[2])
            if (start != null && end != null && end > start.plusDays(27)) start to end else null
        }.groupBy({ it.first }, { it.second })
        return periods.entries.maxWithOrNull(compareBy({ it.value.size }, { it.key }))?.value?.min()
    }

    private fun day(text: String): LocalDate? {
        val numbers = Regex("\\d+").findAll(text).map { it.value.toInt() }.toList()
        val name = Regex("[a-z]{3}", RegexOption.IGNORE_CASE).find(text)?.value?.lowercase()
        val month = if (name != null) months.indexOf(name) + 1 else numbers.getOrNull(1) ?: return null
        return try {
            LocalDate.of(numbers.last(), month, numbers.first())
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun date(match: MatchResult, month: Int): LocalDate? = try {
        LocalDate.of(match.groupValues[3].toInt(), month, match.groupValues[1].toInt())
    } catch (_: DateTimeException) {
        null
    }
}
