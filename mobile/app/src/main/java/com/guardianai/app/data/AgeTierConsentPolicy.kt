package com.guardianai.app.data

data class AgeTierConsentInfo(
    val mode: String,
    val title: String,
    val description: String,
)

/**
 * Pure helper mapping age_group -> friendly consent mode label & explanation.
 */
object AgeTierConsentPolicy {
    fun forAgeGroup(ageGroup: String?): AgeTierConsentInfo = when (ageGroup?.trim()?.uppercase()) {
        "KIDS_6_10" -> AgeTierConsentInfo(
            mode = "PARENT_GUIDED",
            title = "Parent-guided safety",
            description = "Simple, parent-guided defaults with clear explanations for young kids.",
        )
        "PRETEEN_11_14" -> AgeTierConsentInfo(
            mode = "CO_MANAGED",
            title = "Co-managed balance",
            description = "Parents and preteens review sharing choices together.",
        )
        else -> AgeTierConsentInfo(
            mode = "TRANSPARENT_CONSENT",
            title = "Full teen transparency",
            description = "Teens control sharing toggles with full visibility into what is shared.",
        )
    }
}
