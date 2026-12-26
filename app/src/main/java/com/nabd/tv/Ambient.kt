package com.nabd.tv

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * The light of the title on screen: on the TV pages with a full-screen picture the page, the focus ring and the main button
 * take their colour from it. The moving colours are read only while drawing, so a change of title repaints but never
 * recomposes the page. Everywhere else (and when the picture has no clear colour) they are the theme's own.
 */
internal object Ambient {
    private var owner: Any? = null
    var picked by mutableStateOf<ArtworkPalette?>(null)
        private set

    /** Focus ring, page background and fill of the main button, as they are at this moment. */
    val ring = Animatable(AccentPalettes[0].dark)
    val page = Animatable(Color(0xFF06121F))
    val button = Animatable(Color(0xFFEAF7FF))

    fun show(by: Any, palette: ArtworkPalette?) { owner = by; picked = palette }
    /** A page that is gone takes its light with it, unless the next page already brought its own. */
    fun clear(by: Any) { if (owner === by) { owner = null; picked = null } }

    /** Accent for the few marks drawn with a plain colour. */
    val accent: Color get() = picked?.let { ambientTone(it.accent, Ui.dark) } ?: Accent
}

/** Moves the colours of [Ambient] towards what is on screen. */
@Composable
internal fun AmbientDriver() {
    val p = Ambient.picked
    val ring = Ambient.accent
    val page = if (p == null) Bg else ambientPage(p.primary, Bg, Ui.dark, Ui.black)
    val button = if (p == null) Ink else ring
    LaunchedEffect(ring) { Ambient.ring.animateTo(ring, tween(600)) }
    LaunchedEffect(page) { Ambient.page.animateTo(page, tween(600)) }
    LaunchedEffect(button) { Ambient.button.animateTo(button, tween(600)) }
}

/** [c] made light enough (dark theme) or dark enough (light theme) for a ring on the page and for the page's colour as text on it. */
internal fun ambientTone(c: Color, dark: Boolean): Color {
    var t = c
    repeat(24) {
        if (if (dark) t.luminance() >= 0.34f else t.luminance() <= 0.16f) return t
        t = lerp(t, if (dark) Color.White else Color.Black, 0.1f)
    }
    return t
}

/** Page background with a breath of [c] in it, as dark (or light) as the theme's own. The true black option stays black. */
internal fun ambientPage(c: Color, bg: Color, dark: Boolean, black: Boolean): Color = when {
    dark && black -> bg
    dark -> lerp(Color.Black, c, 0.28f)
    else -> lerp(bg, c, 0.07f)
}

private fun DrawScope.cornerOf(shape: Shape): Float =
    (shape.createOutline(size, layoutDirection, this) as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f

/** The mark of focus: a ring just inside the edge of a card, row or tile. */
internal fun Modifier.focusRing(shape: Shape): Modifier = drawWithContent {
    drawContent()
    val w = FocusRing.toPx()
    val r = (cornerOf(shape) - w / 2).coerceAtLeast(0f)
    drawRoundRect(Ambient.ring.value, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r, r), Stroke(w))
}

/** Soft light around the card under the remote, while a picture lights the page. Goes before the card's own clip. */
internal fun Modifier.focusGlow(on: Boolean, shape: Shape): Modifier = if (!on) this else drawBehind {
    if (Ambient.picked == null) return@drawBehind
    val r = cornerOf(shape)
    for (i in 1..6) {
        val out = i * 3.dp.toPx()
        drawRoundRect(Ambient.ring.value.copy(alpha = 0.055f), Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(r + out, r + out))
    }
}
