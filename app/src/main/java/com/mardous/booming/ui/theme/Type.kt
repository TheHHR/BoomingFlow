package com.mardous.booming.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.mardous.booming.R

val GoogleSansFlex = FontFamily(
    Font(R.font.googlesansflex_extralight, FontWeight.ExtraLight),
    Font(R.font.googlesansflex_light, FontWeight.Light),
    Font(R.font.googlesansflex_regular, FontWeight.Normal),
    Font(R.font.googlesansflex_medium, FontWeight.Medium),
    Font(R.font.googlesansflex_semibold, FontWeight.SemiBold),
    Font(R.font.googlesansflex_bold, FontWeight.Bold),
    Font(R.font.googlesansflex_extrabold, FontWeight.ExtraBold)
)

val defaultTypography = Typography()
val customTypography = Typography(fontFamily = GoogleSansFlex)
