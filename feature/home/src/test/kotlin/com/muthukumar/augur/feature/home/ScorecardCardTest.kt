package com.muthukumar.augur.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** M6: the weekly scorecard card's line under "Your next app was in the row N times in 10". */
class ScorecardCardTest {
    @Test fun changeFromLastWeek() {
        assertEquals("This week · up from 6 in 10 · Corrections (4)", scoreBody(HomeCard.Score(0, 7, 6, 4)))
        assertEquals("This week · down from 8 in 10 · Corrections (0)", scoreBody(HomeCard.Score(0, 7, 8, 0)))
        assertEquals("This week · same as last week · Corrections (1)", scoreBody(HomeCard.Score(0, 7, 7, 1)))
        assertEquals("This week · Corrections (2)", scoreBody(HomeCard.Score(0, 7, null, 2)))
    }
}
