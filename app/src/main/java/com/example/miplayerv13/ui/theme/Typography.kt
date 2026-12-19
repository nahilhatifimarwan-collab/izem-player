package com.example.miplayerv13.ui.theme

import android.content.Context
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

object AppFonts {
    /**
     * Builds a proper multi-weight FontFamily pairing the bundled SF-Pro-Display-Bold.otf
     * for Bold/SemiBold display clarity with crisp sans-serif weights for Regular/Medium body text.
     * Prevents all weights from rendering uniformly bold.
     */
    fun getSFPro(context: Context): FontFamily {
        return try {
            FontFamily(
                Font(
                    familyName = DeviceFontFamilyName("sans-serif"),
                    weight = FontWeight.Normal
                ),
                Font(
                    familyName = DeviceFontFamilyName("sans-serif-medium"),
                    weight = FontWeight.Medium
                ),
                Font(
                    path = "SF-Pro-Display-Bold.otf",
                    assetManager = context.assets,
                    weight = FontWeight.SemiBold
                ),
                Font(
                    path = "SF-Pro-Display-Bold.otf",
                    assetManager = context.assets,
                    weight = FontWeight.Bold
                )
            )
        } catch (_: Exception) {
            FontFamily.SansSerif
        }
    }
}
