package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AgeTierConsentPolicyTest {
    @Test
    fun mapsAllThreeAgeTiers() {
        val kids = AgeTierConsentPolicy.forAgeGroup("KIDS_6_10")
        assertEquals("PARENT_GUIDED", kids.mode)
        assertEquals("Parent-guided safety", kids.title)

        val preteen = AgeTierConsentPolicy.forAgeGroup("PRETEEN_11_14")
        assertEquals("CO_MANAGED", preteen.mode)
        assertEquals("Co-managed balance", preteen.title)

        val teen = AgeTierConsentPolicy.forAgeGroup("TEEN_15_17")
        assertEquals("TRANSPARENT_CONSENT", teen.mode)
        assertEquals("Full teen transparency", teen.title)
    }
}
