package com.afternet.protocol

/**
 * Deterministic protocol-level classification helpers shared identically with gateway triage logic.
 * Pure Kotlin/JVM with zero Android dependencies.
 */
object EmergencyIntelligence {
    const val SAFE_CHECKIN_PREFIX = "[SAFE CHECK-IN]"

    enum class ResourceNeed(val code: String, val label: String) {
        MEDICAL_TRAUMA("MEDICAL_TRAUMA", "Medical / Trauma"),
        SEARCH_EXTRACTION("SEARCH_EXTRACTION", "Search & Extraction"),
        BOAT_EVACUATION("BOAT_EVACUATION", "Boat / Flood Evac"),
        FIRE_HAZMAT("FIRE_HAZMAT", "Fire / Hazmat"),
        WATER_SHELTER("WATER_SHELTER", "Water / Shelter"),
        VULNERABLE_GROUP("VULNERABLE_GROUP", "Children / Elderly / Vulnerable"),
    }

    private val MEDICAL_KEYWORDS = listOf(
        "injur", "bleed", "trauma", "medic", "ambulance", "insulin", "fracture", "unconscious", "breathing",
    )
    private val SEARCH_KEYWORDS = listOf(
        "trapped", "collaps", "rubble", "debris", "buried", "stuck",
    )
    private val BOAT_KEYWORDS = listOf(
        "flood", "stranded", "rooftop", "submerged", "boat", "rising water",
    )
    private val FIRE_KEYWORDS = listOf(
        "fire", "smoke", "burn", "explosion", "gas leak", "transformer",
    )
    private val WATER_SHELTER_KEYWORDS = listOf(
        "water", "shelter", "food", "ration", "blanket", "dehydrat",
    )
    private val VULNERABLE_KEYWORDS = listOf(
        "child", "infant", "baby", "elderly", "pregnant", "disabled", "wheelchair",
    )

    /** True when the SOS payload is a voluntary survivor welfare / "I am safe" check-in. */
    fun isWelfareCheckIn(content: String): Boolean =
        content.trimStart().startsWith(SAFE_CHECKIN_PREFIX, ignoreCase = true)

    /**
     * Extracts deterministic operational resource tags from canonical category + description.
     * Welfare check-ins suppress urgent rescue/medical/fire tags unless water/shelter or vulnerable-group needs appear.
     */
    fun extractResourceNeeds(category: String, content: String): List<ResourceNeed> {
        val cat = category.trim().uppercase(java.util.Locale.ROOT)
        val lower = content.lowercase(java.util.Locale.ROOT)
        val isWelfare = isWelfareCheckIn(content)
        val needs = mutableListOf<ResourceNeed>()

        if (!isWelfare) {
            if (cat == "MEDICAL" || MEDICAL_KEYWORDS.any { lower.contains(it) }) {
                needs += ResourceNeed.MEDICAL_TRAUMA
            }
            if (cat == "RESCUE" || cat == "STRUCTURAL" || SEARCH_KEYWORDS.any { lower.contains(it) }) {
                needs += ResourceNeed.SEARCH_EXTRACTION
            }
            if (cat == "FLOOD" || BOAT_KEYWORDS.any { lower.contains(it) }) {
                needs += ResourceNeed.BOAT_EVACUATION
            }
            if (cat == "FIRE" || FIRE_KEYWORDS.any { lower.contains(it) }) {
                needs += ResourceNeed.FIRE_HAZMAT
            }
        }

        if (WATER_SHELTER_KEYWORDS.any { lower.contains(it) }) {
            needs += ResourceNeed.WATER_SHELTER
        }
        if (VULNERABLE_KEYWORDS.any { lower.contains(it) }) {
            needs += ResourceNeed.VULNERABLE_GROUP
        }

        return needs
    }
}
