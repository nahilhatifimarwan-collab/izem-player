package com.example.miplayerv13

import androidx.compose.ui.graphics.Color
import com.example.miplayerv13.screens.decadeOfVerifiedYear
import com.example.miplayerv13.ui.theme.IzemDarkBackground
import com.example.miplayerv13.ui.theme.IzemDarkSurface
import com.example.miplayerv13.ui.theme.IzemLightBackground
import com.example.miplayerv13.ui.theme.IzemOakWarm
import com.example.miplayerv13.ui.theme.contrastForegroundOn
import org.junit.Assert.assertEquals
import org.junit.Test

class IzemEditorialLogicTest {
    @Test
    fun decadeBucketing_mapsVerifiedYearsDeterministically() {
        assertEquals("Clásicos", decadeOfVerifiedYear(1954))
        assertEquals("1960s", decadeOfVerifiedYear(1968))
        assertEquals("1970s", decadeOfVerifiedYear(1975))
        assertEquals("1980s", decadeOfVerifiedYear(1984))
        assertEquals("1990s", decadeOfVerifiedYear(1999))
        assertEquals("2000s", decadeOfVerifiedYear(2007))
        assertEquals("2010s", decadeOfVerifiedYear(2016))
        assertEquals("2020s", decadeOfVerifiedYear(2024))
    }

    @Test
    fun contrastForegroundOn_returnsHighContrastInkForWarmIvoryOakAndObsidian() {
        val espressoInk = Color(0xFF1A1713)
        val boneIvoryInk = Color(0xFFF7F4EE)

        assertEquals(espressoInk, contrastForegroundOn(IzemLightBackground))
        assertEquals(espressoInk, contrastForegroundOn(IzemOakWarm))
        assertEquals(boneIvoryInk, contrastForegroundOn(IzemDarkBackground))
        assertEquals(boneIvoryInk, contrastForegroundOn(IzemDarkSurface))
    }
}
