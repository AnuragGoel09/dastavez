package com.anurag.dastavez.core.classify

/** Works out whether a vehicle document is about a bike or a car. */
object VehicleKind {
    const val BIKE = "Bike"
    const val CAR = "Car"
    const val UNKNOWN = "Vehicle"

    private val bike = Regex(
        "motor ?cycle|m-cycle|motorbike|scooter|scooty|two[ -]?wheeler|\\b2WN?\\b|helmet|" +
            "royal enfield|hero moto|honda motorcycle|tvs motor|bajaj auto|suzuki motorcycle|yamaha|\\bktm\\b|kawasaki|\\bjawa\\b|" +
            "ather energy|ola electric|activa|splendor|pulsar|apache rt|\\bcb ?shine|unicorn|bullet 350|classic 350|hunter 350|himalayan|" +
            "\\bjupiter\\b|access 125|\\bdio\\b|ntorq|\\bfz-?s|\\br15\\b|\\bmt-?15\\b|raider 125|passion (pro|plus)|hf deluxe|avenger|platina|glamour|xpulse|\\bchetak\\b",
        RegexOption.IGNORE_CASE,
    )
    private val car = Regex(
        "motor ?car|private car|\\bLMV\\b|four[ -]?wheeler|maruti|hyundai|tata motors|mahindra|toyota|\\bkia\\b|skoda|volkswagen|honda cars|" +
            "\\bswift\\b|baleno|creta|nexon|wagon ?r|\\balto\\b|brezza|ertiga|seltos|tiago|scorpio|\\bthar\\b|\\bxuv|innova|fortuner",
        RegexOption.IGNORE_CASE,
    )
    private val engine = Regex("(\\d{2,4})(?:\\.\\d+)? ?cc\\b", RegexOption.IGNORE_CASE)

    /** Null when the text gives no clear answer. */
    fun of(text: String): String? {
        val size = engine.find(text)?.groupValues?.get(1)?.toInt()
        val bikes = bike.findAll(text).count() + if (size != null && size in 49..450) 1 else 0
        val cars = car.findAll(text).count() + if (size != null && size >= 750) 1 else 0
        return when {
            bikes > cars -> BIKE
            cars > bikes -> CAR
            else -> null
        }
    }
}

/** Registration and chassis numbers, used to link papers of the same vehicle. */
object VehicleIds {
    private val registration =
        Regex("""\b([A-Z]{2}[ -]?\d{1,2}[ -]?[A-Z]{1,3}[ -]?\d{4}|\d{2}[ -]?BH[ -]?\d{4}[ -]?[A-Z]{1,2})\b""")
    private val chassis = Regex("""\b(?=[A-Z0-9]*\d)(?=[A-Z0-9]*[A-Z])[A-HJ-NPR-Z0-9]{17}\b""")

    /** A new bike has no plate for some weeks, only a chassis number. */
    fun isChassis(id: String): Boolean = chassis.matches(id)

    fun registration(text: String): String? =
        registration.find(text.uppercase())?.value?.filter { it.isLetterOrDigit() }

    /** Also finds a number that the text reader got slightly wrong, such as O for 0. */
    fun appearsIn(text: String, id: String): Boolean = canonical(text).contains(canonical(id))

    private fun canonical(value: String) = buildString {
        for (c in value.uppercase()) {
            when (c) {
                'O', 'Q', 'D' -> append('0')
                'I', 'L' -> append('1')
                'Z' -> append('2')
                'S' -> append('5')
                'B' -> append('8')
                else -> if (c.isLetterOrDigit()) append(c)
            }
        }
    }

    fun all(text: String): List<String> {
        val upper = text.uppercase()
        return (registration.findAll(upper) + chassis.findAll(upper))
            .map { match -> match.value.filter { it.isLetterOrDigit() } }.distinct().toList()
    }
}

/** Finds a bike or car by its name, for papers without a number, such as an invoice made before registration. */
object VehicleNames {
    private val makers = setOf(
        "royal", "enfield", "honda", "hero", "bajaj", "tvs", "yamaha", "suzuki", "ktm", "jawa", "kawasaki", "ather", "ola", "vespa", "triumph",
        "maruti", "hyundai", "tata", "mahindra", "toyota", "kia", "skoda", "volkswagen", "renault", "nissan", "ford", "mg", "jeep",
    )
    private val plain = setOf(
        "my", "the", "our", "a", "bike", "car", "scooter", "scooty", "motorcycle", "vehicle", "new", "old", "first", "second", "family", "daily", "office",
        "black", "white", "red", "blue", "grey", "gray", "silver", "green",
    )
    private val bankCode = Regex("swift[ /-]*(bic|code)|bic[ /-]*swift")

    fun appearsIn(text: String, name: String): Boolean {
        val words = Regex("[a-z]+|\\d+").findAll(name.lowercase()).map { it.value }.filter { it !in plain }.toList()
        val (maker, model) = words.partition { it in makers }
        if (model.isEmpty()) return false // "Honda" alone says too little.
        val paper = text.lowercase().replace(bankCode, " ")
        // In this order and next to each other: "Classic 350", "CLASSIC-350" and "Classic350", but not "350 for a classic".
        val together = model.joinToString("[^a-z0-9]{0,3}") { Regex.escape(it) }
        // "CB350" also stands for "CB350RS", but "Classic 350" is not "Classic 3500".
        val end = if (model.last().first().isDigit()) "(?!\\d|[a-z]{4})" else "(?![a-z0-9])"
        if (!Regex("(?<![a-z0-9])$together$end").containsMatchIn(paper)) return false
        val makerSeen = maker.isNotEmpty() && maker.all { Regex("(?<![a-z])$it(?![a-z])").containsMatchIn(paper) }
        return when {
            model.sumOf { it.length } < 5 -> makerSeen // "City" or "R15" can mean other things.
            model.size == 1 -> makerSeen || maker.isEmpty()
            else -> true
        }
    }

    /**
     * Null when the paper has a registration number, a chassis number that is not this vehicle's, or fits two vehicles.
     * [own] holds registration and known chassis numbers.
     */
    fun find(text: String, fileName: String, own: Map<String, Vehicle>): Vehicle? {
        if (VehicleIds.registration(text) != null) return null
        val vehicle = own.values.distinct().filter { appearsIn("$text\n$fileName", it.name) }.let { if (it.size == 1) it.first() else return null }
        val chassisKnown = own.any { (id, owner) -> id.length == CHASSIS && owner == vehicle }
        val chassisOnPaper = VehicleIds.all(text).any { it.length == CHASSIS }
        return if (chassisKnown && chassisOnPaper) null else vehicle
    }

    private const val CHASSIS = 17
}
