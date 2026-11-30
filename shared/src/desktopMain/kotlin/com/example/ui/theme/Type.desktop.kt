package com.example.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

actual fun loadOrbiFontFamilies(): OrbiFontFamilies = OrbiFontFamilies(
    spaceGrotesk = FontFamily(
        Font(resource = "font/space_grotesk.ttf", weight = FontWeight.Normal),
        Font(resource = "font/space_grotesk.ttf", weight = FontWeight.Medium),
        Font(resource = "font/space_grotesk.ttf", weight = FontWeight.SemiBold),
        Font(resource = "font/space_grotesk.ttf", weight = FontWeight.Bold),
    ),
    plusJakartaSans = FontFamily(
        Font(resource = "font/plus_jakarta_sans.ttf", weight = FontWeight.Normal),
        Font(resource = "font/plus_jakarta_sans.ttf", weight = FontWeight.Medium),
        Font(resource = "font/plus_jakarta_sans.ttf", weight = FontWeight.SemiBold),
        Font(resource = "font/plus_jakarta_sans.ttf", weight = FontWeight.Bold),
    ),
    jetBrainsMono = FontFamily(
        Font(resource = "font/jetbrains_mono.ttf", weight = FontWeight.Normal),
        Font(resource = "font/jetbrains_mono.ttf", weight = FontWeight.Medium),
        Font(resource = "font/jetbrains_mono.ttf", weight = FontWeight.SemiBold),
    ),
)
