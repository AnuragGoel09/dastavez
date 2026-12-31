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
    /** Only for an RC: until when it says that the PUC is valid. */
    val pucUntil: Long? = null,
)

/** One place in a pack. Any of [types] fills it. */
data class Slot(val name: String, val types: List<String>, val category: String, val optional: Boolean = false)

data class Pack(val id: String, val name: String, val slots: List<Slot>, val vehicle: Vehicle? = null)

/** With [fromRc] the paper itself is missing, but [document], the RC, lists its date. */
data class FilledSlot(val slot: Slot, val document: PackDocument?, val expired: Boolean, val expiresSoon: Boolean, val fromRc: Boolean = false)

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
        val own = documents
            .filter { it.type in slot.types && belongs(it, pack.vehicle) }
            .sortedWith(
                compareBy<PackDocument> { it.expiryEpochDay != null && it.expiryEpochDay < today }
                    .thenBy { slot.types.indexOf(it.type) }
                    .thenByDescending { it.expiryEpochDay ?: 0L }
                    .thenByDescending { it.addedAt },
            ).firstOrNull()
        val listed = if (own == null && Kind.PUC in slot.types) pucFromRc(documents, pack.vehicle) else null
        val best = own ?: listed
        val left = best?.expiryEpochDay?.minus(today)
        FilledSlot(slot, best, expired = left != null && left < 0, expiresSoon = left != null && left in 0..30, fromRc = listed != null)
    }

    private fun pucFromRc(documents: List<PackDocument>, vehicle: Vehicle?): PackDocument? =
        documents.filter { it.type == Kind.RC && it.pucUntil != null && vehicle != null && belongs(it, vehicle) }
            .maxByOrNull { it.pucUntil ?: 0L }?.let { it.copy(expiryEpochDay = it.pucUntil) }

    /** A vehicle paper is shown only when its number matches. The licence belongs to the rider, not a vehicle. */
    private fun belongs(document: PackDocument, vehicle: Vehicle?): Boolean =
        vehicle == null || document.type == Kind.LICENCE || document.vehicleNumber == vehicle.number
}
