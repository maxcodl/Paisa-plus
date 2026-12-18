package com.paisaplus.compose.ui

import com.paisaplus.compose.ui.components.rankNames
import org.junit.Assert.assertEquals
import org.junit.Test

class RankNamesTest {
    // Most used first, as the view model hands them over.
    private val names = listOf("Amina", "Reliancesmart", "Lulu Group Indi", "Amazon Pay", "Barkath Restaurant", "Reliance Retail")

    @Test fun spacesAndCaseIgnored() = assertEquals(listOf("Reliancesmart"), rankNames("reliance smart", names))
    @Test fun wordStarts() = assertEquals(listOf("Lulu Group Indi"), rankNames("lu gr", names))
    @Test fun lettersInOrder() = assertEquals(listOf("Amazon Pay"), rankNames("amzn", names))
    @Test fun startsWithBeforeContains() = assertEquals(listOf("Reliancesmart", "Reliance Retail", "Barkath Restaurant"), rankNames("re", names).take(3))
    @Test fun exactNameHidden() = assertEquals(emptyList<String>(), rankNames("amina", names))
    @Test fun emptyShowsMostUsed() = assertEquals(names.take(6), rankNames("", names))
}
