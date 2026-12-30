package com.anurag.dastavez.core.classify

/** Names of document types that other code refers to. */
object DocumentKinds {
    const val RC = "RC"
    const val INSURANCE = "Insurance"
    const val PUC = "PUC"
    const val LICENCE = "Driving Licence"
    const val AADHAAR = "Aadhaar"
    const val PAN = "PAN Card"
    const val PASSPORT = "Passport"
    const val VOTER = "Voter ID"
    const val CLASS_10 = "Class 10 Marksheet"
    const val CLASS_12 = "Class 12 Marksheet"
    const val MARKSHEET = "Marksheet"
    const val DEGREE = "Degree Certificate"
    const val RESUME = "Resume"
    const val EXPERIENCE = "Experience Letter"
    const val OFFER = "Offer Letter"
    const val RENT_AGREEMENT = "Rent Agreement"

    /** Shown first in a category. Everything else sits under "Other papers". */
    val key = setOf(
        RC, INSURANCE, PUC, LICENCE, AADHAAR, PAN, PASSPORT, VOTER, CLASS_10, CLASS_12, DEGREE,
        RESUME, EXPERIENCE, OFFER, RENT_AGREEMENT, "Health Insurance", "Form 16", "Income Tax Return",
    )

    /** Offered when the user corrects a document by hand. */
    val choices = listOf(
        LICENCE, RC, INSURANCE, PUC, "Invoice", "Service Bill", AADHAAR, PAN, PASSPORT, "Passport Receipt", VOTER,
        CLASS_10, CLASS_12, MARKSHEET, DEGREE, "Admit Card", "Question Paper", RESUME, OFFER, EXPERIENCE, "Payslip",
        RENT_AGREEMENT, "Rent Receipt", "Bank Statement", "Form 16", "Income Tax Return", "Health Insurance", "Life Insurance", "Medical Record", "Ticket",
    )

    private val class12 = Regex("(second|2nd|ii)( year)? (puc|pre-? ?university)|(puc|pre-? ?university)( course)? (second|2nd|ii)\\b|senior (school|secondary)|higher secondary|intermediate|class[ :-]*(xii\\b|12)|\\b(12th|xiith|hsc)\\b", RegexOption.IGNORE_CASE)
    private val class10 = Regex("secondary school|matriculation|high school exam|class[ :-]*(x\\b|10)|\\b(10th|xth|sslc)\\b", RegexOption.IGNORE_CASE)

    /** Tells school marksheets from college ones. Also improves documents saved by older versions. */
    fun refine(type: String, text: String): String = when {
        type != MARKSHEET -> type
        class12.containsMatchIn(text) -> CLASS_12
        class10.containsMatchIn(text) -> CLASS_10
        else -> type
    }

    private val boards = listOf(
        "CBSE" to Regex("\\bcbse\\b|central board of secondary", RegexOption.IGNORE_CASE),
        "CISCE" to Regex("\\bc?icse\\b|\\bcisce\\b|council for the indian school", RegexOption.IGNORE_CASE),
        "NIOS" to Regex("\\bnios\\b|national institute of open schooling", RegexOption.IGNORE_CASE),
        "State board" to Regex("state board|board of (school|secondary|high school|intermediate)", RegexOption.IGNORE_CASE),
    )
    private val year = Regex("(?:exam\\w*|year|session|held|passing)[^\\n]{0,30}?\\b((?:19|20)\\d{2})\\b", RegexOption.IGNORE_CASE)

    /** Short facts such as "CBSE, 2017". They contain no name, roll number or marks. */
    fun facts(type: String, text: String): String {
        if (type !in setOf(CLASS_10, CLASS_12, MARKSHEET, DEGREE)) return ""
        val board = if (type == CLASS_10 || type == CLASS_12) boards.firstOrNull { it.second.containsMatchIn(text) }?.first else null
        return listOfNotNull(board, year.find(text)?.groupValues?.get(1)).joinToString(", ")
    }
}
