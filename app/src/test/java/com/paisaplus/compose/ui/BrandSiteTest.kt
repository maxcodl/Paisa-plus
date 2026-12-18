package com.paisaplus.compose.ui

import com.paisaplus.compose.R
import com.paisaplus.compose.ui.components.brandOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrandSiteTest {
    @Test fun knownShopsAndBanksGetTheirMark() {
        assertEquals(R.drawable.brand_swiggy, brandOf("Swiggy Instamart")?.icon)
        assertEquals(R.drawable.brand_zomato, brandOf("Zomato Limited")?.icon)
        assertEquals(R.drawable.brand_zepto, brandOf("Zepto")?.icon)
        assertEquals(R.drawable.brand_amazon, brandOf("Amazon Pay Later")?.icon)
        assertEquals(R.drawable.brand_claude, brandOf("Claude Subscription")?.icon)
        assertEquals(R.drawable.brand_icici, brandOf("ICICI Bank")?.icon)
        assertEquals(R.drawable.brand_sbi, brandOf("SBI Mastercard")?.icon)
    }

    @Test fun moreSpecificNamesWinAndLookalikesDoNotMatch() {
        assertEquals(R.drawable.brand_googleplay, brandOf("Google play gift card")?.icon)
        assertEquals(R.drawable.brand_google, brandOf("Google")?.icon)
        assertEquals(R.drawable.brand_jiomart, brandOf("JioMart")?.icon)
        assertNull(brandOf("Olive Foods"))
        assertNull(brandOf("Cochin Cafe"))
        assertNull(brandOf("Amina"))
        assertNull(brandOf("Jameela Sh")) // not Jio
    }
}
