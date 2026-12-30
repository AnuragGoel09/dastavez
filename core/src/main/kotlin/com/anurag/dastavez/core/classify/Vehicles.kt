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
