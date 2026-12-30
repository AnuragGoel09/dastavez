package com.anurag.dastavez.core.packs

import com.anurag.dastavez.core.classify.DocumentKinds as Kind
import com.anurag.dastavez.core.classify.Vehicle

data class PackDocument(
    val id: Long,
    val type: String,
    val category: String,
    val vehicleNumber: String?,
    val expiryEpochDay: Long?,
    val addedAt: Long,
)

/** One place in a pack. Any of [types] fills it. */
data class Slot(val name: String, val types: List<String>, val category: String, val optional: Boolean = false)

data class Pack(val id: String, val name: String, val slots: List<Slot>, val vehicle: Vehicle? = null)

data class FilledSlot(val slot: Slot, val document: PackDocument?, val expired: Boolean, val expiresSoon: Boolean)

/** Documents grouped by when they are needed. A document can be in many packs without being copied. */
object Packs {
    private fun slot(type: String, category: String, name: String = type, optional: Boolean = false) = Slot(name, listOf(type), category, optional)
    private val identity = Slot("ID proof", listOf(Kind.AADHAAR, Kind.PASSPORT, Kind.VOTER, Kind.PAN), "Identity")

    val everyday = listOf(
        Pack(
            "job", "Job application",
            listOf(
                slot(Kind.RESUME, "Work"), slot(Kind.CLASS_10, "Education"), slot(Kind.CLASS_12, "Education"),
                slot(Kind.DEGREE, "Education"), slot(Kind.EXPERIENCE, "Work", optional = true), identity,
            ),
        ),
        Pack(
            "admission", "Admission",
            listOf(slot(Kind.CLASS_10, "Education"), slot(Kind.CLASS_12, "Education"), slot(Kind.DEGREE, "Education", optional = true), identity),
        ),
        Pack("rent", "Renting", listOf(slot(Kind.AADHAAR, "Identity"), slot(Kind.PAN, "Identity"), slot(Kind.RENT_AGREEMENT, "House"))),
    )

    fun forVehicle(vehicle: Vehicle) = Pack(
        "vehicle-${vehicle.number}", "${vehicle.kind} check",
        listOf(
            slot(Kind.LICENCE, "Identity", name = "DL"), slot(Kind.RC, vehicle.kind),
            slot(Kind.INSURANCE, vehicle.kind), slot(Kind.PUC, vehicle.kind),
        ),
        vehicle,
    )

    fun fill(pack: Pack, documents: List<PackDocument>, today: Long): List<FilledSlot> = pack.slots.map { slot ->
        val best = documents
            .filter { it.type in slot.types && belongs(it, pack.vehicle) }
            .sortedWith(
                compareBy<PackDocument> { it.expiryEpochDay != null && it.expiryEpochDay < today }
                    .thenBy { slot.types.indexOf(it.type) }
                    .thenByDescending { it.expiryEpochDay ?: 0L }
                    .thenByDescending { it.addedAt },
            ).firstOrNull()
        val left = best?.expiryEpochDay?.minus(today)
        FilledSlot(slot, best, expired = left != null && left < 0, expiresSoon = left != null && left in 0..30)
    }

    /** A vehicle paper is shown only when its number matches. The licence belongs to the rider, not a vehicle. */
    private fun belongs(document: PackDocument, vehicle: Vehicle?): Boolean =
        vehicle == null || document.type == Kind.LICENCE || document.vehicleNumber == vehicle.number
}
