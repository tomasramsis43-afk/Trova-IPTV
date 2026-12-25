package com.nabd.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.ExperimentalTvMaterial3Api

/** Almarai (SIL Open Font License, see assets/licenses): one clear face for Arabic and Latin, shipped so every box shows the same letters. */
val AppFont = FontFamily(
    Font(R.font.almarai_regular, FontWeight.Normal),
    Font(R.font.almarai_bold, FontWeight.Bold),
    Font(R.font.almarai_extrabold, FontWeight.ExtraBold)
)

@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = Ui.dark
    androidx.tv.material3.MaterialTheme(
        colorScheme = if (dark) androidx.tv.material3.darkColorScheme(
            primary = AccentFill, onPrimary = OnAccent, background = Bg, onBackground = Ink,
            surface = Surf, onSurface = Ink, surfaceVariant = SurfHigh, onSurfaceVariant = TextSecondary,
        ) else androidx.tv.material3.lightColorScheme(
            primary = AccentFill, onPrimary = OnAccent, background = Bg, onBackground = Ink,
            surface = Surf, onSurface = Ink, surfaceVariant = SurfHigh, onSurfaceVariant = TextSecondary,
        )
    ) {
        androidx.compose.material3.MaterialTheme(
            colorScheme = if (dark) androidx.compose.material3.darkColorScheme(
                primary = AccentFill, onPrimary = OnAccent, background = Bg, onBackground = Ink,
                surface = Surf, onSurface = Ink, surfaceVariant = SurfHigh, onSurfaceVariant = TextSecondary,
            ) else androidx.compose.material3.lightColorScheme(
                primary = AccentFill, onPrimary = OnAccent, background = Bg, onBackground = Ink,
                surface = Surf, onSurface = Ink, surfaceVariant = SurfHigh, onSurfaceVariant = TextSecondary,
            ),
            content = {
                val device = rememberDevice()
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.tv.material3.LocalContentColor provides Ink,
                    androidx.compose.material3.LocalContentColor provides Ink,
                    androidx.tv.material3.LocalTextStyle provides androidx.tv.material3.LocalTextStyle.current.copy(fontFamily = AppFont),
                    androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(fontFamily = AppFont),
                    LocalDevice provides device,
                    androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides followRemote(device),
                    // The whole interface is Arabic, so it must read right-to-left even on a TV box
                    // that was set up with an English system locale. Screens that hold technical,
                    // directional content (player, setup, some VOD lists) opt back into LTR locally.
                    androidx.compose.ui.platform.LocalLayoutDirection provides (if (Lang.rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr),
                    content = content
                )
            }
        )
    }
}
