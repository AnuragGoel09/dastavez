package com.anurag.dastavez.core.meaning

import com.anurag.dastavez.core.classify.ClassificationInput

/** Turns text into numbers that stand for its meaning. Null when the model is unavailable. */
fun interface TextEmbedder {
    suspend fun embed(text: String): FloatArray?
}

/**
 * [category] is set only for kinds the fixed rules do not know. A blank [type] means "not worth keeping".
 * [title] is a name for this one paper, when somebody suggested one.
 */
data class MeaningLabel(val type: String, val description: String, val category: String? = null, val title: String? = null)

data class MeaningScore(val label: MeaningLabel, val score: Float)

/**
 * STRATEGY: a second opinion next to the exact rules. It takes several papers at once, because an online service
 * is then asked less often. The answer holds one list per paper, best match first. An empty list means "no opinion".
 * Null means that it could not be asked right now, so the paper should be shown to it later.
 */
fun interface SecondOpinion {
    suspend fun rank(papers: List<ClassificationInput>): List<List<MeaningScore>?>
}

/** Finds the label whose description is closest in meaning to a document. It never invents a label. */
class MeaningClassifier(
    private val embedder: TextEmbedder,
    private val labels: List<MeaningLabel> = MeaningLabels.all,
) : SecondOpinion {
    private var prototypes: List<Pair<MeaningLabel, FloatArray>>? = null

    override suspend fun rank(papers: List<ClassificationInput>) = papers.map { rank(it.text, it.fileName) }

    /** Best match first, one score per type. Empty when there is too little text or no model. */
    suspend fun rank(text: String, fileName: String): List<MeaningScore> {
        val useful = text.replace(Regex("\\s+"), " ").trim().take(MAX_CHARS)
        if (useful.count { it.isLetter() } < MIN_LETTERS) return emptyList()
        val known = prototypes ?: load() ?: return emptyList()
        val document = embedder.embed(PREFIX + fileName.substringBeforeLast('.') + ". " + useful) ?: return emptyList()
        return known.map { (label, vector) -> MeaningScore(label, cosine(document, vector)) }
            .sortedByDescending { it.score }
            .distinctBy { it.label.type to it.label.category }
    }

    private suspend fun load(): List<Pair<MeaningLabel, FloatArray>>? {
        val loaded = labels.map { label -> label to (embedder.embed(PREFIX + label.description) ?: return null) }
        prototypes = loaded
        return loaded
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var dot = 0.0; var x = 0.0; var y = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; x += a[i] * a[i]; y += b[i] * b[i] }
        return if (x == 0.0 || y == 0.0) 0f else (dot / Math.sqrt(x * y)).toFloat()
    }

    private companion object {
        const val PREFIX = "task: classification | text: " // The wording EmbeddingGemma 2 was trained with.
        const val MAX_CHARS = 1500 // The title and purpose are at the top of a document.
        const val MIN_LETTERS = 60
    }
}

object MeaningLabels {
    private fun label(type: String, description: String) = MeaningLabel(type, description)
    private fun extra(category: String, type: String, description: String) = MeaningLabel(type, description, category)
    private fun ordinary(description: String) = MeaningLabel("", description)

    val all = listOf(
        label("RC", "Vehicle registration certificate with owner name, chassis number, engine number and fuel type"),
        label("Insurance", "Motor insurance policy for a bike or car with premium, own damage and third party cover"),
        label("PUC", "Pollution under control certificate with vehicle emission test readings"),
        label("Invoice", "Sale invoice for buying a motorcycle or car from a dealer, with ex-showroom price"),
        label("Service Bill", "Workshop bill for servicing a vehicle, with spare parts and labour charges"),
        label("Driving Licence", "Driving licence card with vehicle classes and validity"),
        label("Aadhaar", "Aadhaar identity card issued by the Unique Identification Authority of India"),
        label("PAN Card", "Permanent Account Number card issued by the Income Tax Department"),
        label("Passport", "Passport booklet page of the Republic of India with nationality and date of expiry"),
        label("Passport Receipt", "Passport application receipt or appointment letter listing the documents to bring"),
        label("Voter ID", "Voter identity card issued by the Election Commission of India"),
        label("Marksheet", "School or university marksheet with subjects, marks, grades and result"),
        label("Degree Certificate", "Degree or diploma certificate awarded by a university"),
        label("Admit Card", "Examination admit card or hall ticket with roll number and exam centre"),
        label("Question Paper", "Examination question paper with questions, marks and time allowed"),
        label("Resume", "Resume of a person with work experience, skills and education"),
        label("Offer Letter", "Job offer or appointment letter from an employer with salary and joining date"),
        label("Experience Letter", "Experience or relieving letter from a former employer"),
        label("Payslip", "Monthly salary slip with earnings, deductions and net pay"),
        label("Rent Agreement", "House rental agreement between landlord and tenant with rent and deposit"),
        label("Rent Receipt", "Receipt for monthly house rent paid to a landlord"),
        label("Bank Statement", "Bank account statement listing transactions and balance"),
        label("Form 16", "Form 16 certificate of tax deducted at source from salary"),
        label("Income Tax Return", "Income tax return acknowledgement for an assessment year"),
        label("Health Insurance", "Health or medical insurance policy covering hospital expenses"),
        label("Life Insurance", "Life insurance policy with sum assured and nominee"),
        label("Medical Record", "Doctor's prescription, laboratory test report or hospital discharge summary"),
        label("Ticket", "Train, bus or flight ticket or boarding pass for a journey"),
        label("Electricity Bill", "Electricity bill with units consumed and amount due"),
        label("Phone or Internet Bill", "Mobile phone or broadband internet bill"),
        extra("Pets", "Pet Record", "Vaccination card or veterinary record of a dog or cat"),
        extra("Fitness", "Gym Membership", "Gym or fitness membership contract and fee receipt"),
        extra("Warranty", "Warranty", "Warranty card or purchase invoice for an appliance, phone or laptop"),
        extra("Legal", "Legal Paper", "Affidavit, court notice, power of attorney or legal contract"),
        extra("Property", "Property Paper", "Property sale deed, land record or home loan paper"),
        extra("Bills", "Subscription Receipt", "Payment receipt or invoice for an online service or subscription"),
        extra("Certificates", "Course Certificate", "Certificate of completion for an online course, training or competition"),
        extra("Certificates", "Birth or Community Certificate", "Birth, domicile, income or community certificate issued by the government"),
        ordinary("Restaurant menu with dishes and prices"),
        ordinary("Book, novel or textbook chapter"),
        ordinary("Lecture notes, study material or class assignment"),
        ordinary("Company presentation, technical documentation or project report"),
        ordinary("Advertisement, brochure, product catalogue or price list"),
        ordinary("User manual or installation guide for a product"),
        ordinary("News article, magazine or research paper"),
        ordinary("Event invitation, schedule or greeting"),
        ordinary("Chat messages, spreadsheet data or random numbers"),
    )
}
