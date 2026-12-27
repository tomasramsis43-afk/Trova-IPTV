package com.nabd.tv

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

fun hm(t: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))

fun dayHm(t: Long): String =
    java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale("ar")).format(java.util.Date(t))

/** Button that works with both touch and D-pad. Same shape and colors on every device; target size adapts. */
@Composable
fun MBtn(
    text: String,
    filled: Boolean = true,
    modifier: Modifier = Modifier,
    tint: Color = AccentFill,
    icon: Ic? = null,
    description: String? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(Radius.small)
    val pad = PaddingValues(horizontal = if (text.isEmpty() && icon != null) 14.dp else 18.dp, vertical = 0.dp)
    var focused by remember { mutableStateOf(false) }
    val sc by focusScale(focused, 1.05f, 130)
    val m = modifier.heightIn(min = LocalDevice.current.control).scale(sc).onFocusChanged { focused = it.isFocused }
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
    @Composable fun label(color: Color) {
        if (icon != null) NIcon(icon, color, 20.dp)
        if (icon != null && text.isNotEmpty()) Spacer(Modifier.width(8.dp))
        if (text.isNotEmpty()) androidx.compose.material3.Text(text, maxLines = 1, fontWeight = if (color == OnAccent) FontWeight.SemiBold else null, color = color)
    }
    // The strongest contrast with the page, whatever the tint underneath: it has to read at TV distance.
    val ring = if (focused) BorderStroke(2.dp, if (Ui.dark) Color.White else Ink) else null
    if (filled) Button(
        onClick = onClick, modifier = m, shape = shape, contentPadding = pad,
        border = ring,
        colors = ButtonDefaults.buttonColors(containerColor = tint, contentColor = OnAccent)
    ) { label(OnAccent) }
    else OutlinedButton(
        onClick = onClick, modifier = m, shape = shape, contentPadding = pad,
        border = ring ?: BorderStroke(1.dp, if (tint == AccentFill) Hairline else tint.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (!focused) GlassFill else if (Ui.dark) Color(0x2EFFFFFF) else Color.White, contentColor = Ink
        )
    ) { label(Ink) }
}

/** Round glass icon button (header actions). */
@Composable
fun IconBtn(ic: Ic, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Ink, size: androidx.compose.ui.unit.Dp? = null) {
    var focused by remember { mutableStateOf(false) }
    val d = LocalDevice.current
    Box(
        modifier.size(size ?: d.control).onFocusChanged { focused = it.isFocused }
            .glass(CircleShape, focused = focused)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { NIcon(ic, tint, 22.dp) }
}

/**
 * Button on the TV home and title pages. The main action is a solid light button, the others a quiet fill; the focused one is
 * solid with an accent ring standing just outside it, so it reads from the sofa on any artwork.
 */
@Composable
fun PageBtn(
    text: String, modifier: Modifier = Modifier, primary: Boolean = false, selected: Boolean = false,
    icon: Ic? = null, description: String? = null, onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val solid = primary || focused
    val quiet = if (selected) Ambient.accent.copy(alpha = 0.2f) else Ink.copy(alpha = 0.14f)
    val fg = if (solid) Bg else if (selected) Ambient.accent else Ink
    Row(
        modifier.height(LocalDevice.current.control)
            .onFocusChanged { focused = it.isFocused }
            .drawBehind {
                if (!focused) return@drawBehind
                val gap = 4.5.dp.toPx(); val r = 12.dp.toPx() + gap
                drawRoundRect(
                    Ambient.ring.value, topLeft = androidx.compose.ui.geometry.Offset(-gap, -gap),
                    size = androidx.compose.ui.geometry.Size(size.width + 2 * gap, size.height + 2 * gap),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(FocusRing.toPx())
                )
            }
            .clip(RoundedCornerShape(12.dp))
            .drawBehind { drawRect(if (focused) Ink else if (primary) Ambient.button.value else quiet) }
            .semantics { if (description != null) contentDescription = description; this.selected = selected }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = if (text.isEmpty()) 13.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (icon != null) NIcon(icon, fg, 20.dp)
        if (text.isNotEmpty()) androidx.compose.material3.Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Glass search pill. On touch devices it can fill the available width; on TV it stays compact until used.
 * [startTyping]: raise it (from 0) to put the cursor in the field and open the keyboard, e.g. when a search icon opens the field.
 * [toResults]: the remote's Down arrow; moves the focus to the first result and says whether there was one.
 */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, fillWidth: Boolean = false, startTyping: Int = 0, toResults: () -> Boolean = { false }) {
    val d = LocalDevice.current
    // TV: landing on the field with the D-pad only highlights it; typing (keyboard) starts when OK is pressed.
    val remote = d.tv
    var fieldFocused by remember { mutableStateOf(false) }
    var pillFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(!remote) }
    val inputFocus = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val focused = fieldFocused || pillFocused
    LaunchedEffect(editing) { if (remote && editing) runCatching { inputFocus.requestFocus() } }
    LaunchedEffect(startTyping) {
        if (startTyping == 0) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }      // the field has just been added: let it settle first
        if (remote) editing = true else runCatching { inputFocus.requestFocus() }
    }
    val w by animateDpAsState(if (focused || value.isNotEmpty()) 230.dp else 130.dp, tween(160), label = "searchW")
    val shape = RoundedCornerShape(Radius.pill)
    Row(
        (if (fillWidth) modifier.fillMaxWidth() else modifier.width(w)).height(d.control)
            // The text field keeps the arrows for its cursor, so Down is taken before it: it always leaves for the results.
            .then(if (remote) Modifier.onPreviewKeyEvent {
                if (it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown && !toResults()) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                true
            } else Modifier)
            .then(if (remote) Modifier.onFocusChanged { pillFocused = it.isFocused }.clickable { editing = true } else Modifier)
            .glass(shape, focused = focused).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NIcon(Ic.Search, TextSecondary, 18.dp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(tr(R.string.search_hint), color = TextSecondary, fontSize = 13.sp, maxLines = 1)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = Ink, fontSize = 14.sp),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth()
                    .focusRequester(inputFocus)
                    .focusProperties { canFocus = editing }
                    .onFocusChanged { fieldFocused = it.isFocused; if (remote && !it.isFocused) editing = false }
            )
        }
        if (value.isNotEmpty()) {
            Box(Modifier.size(28.dp).clip(CircleShape).clickable { onChange("") }, contentAlignment = Alignment.Center) {
                NIcon(Ic.Close, TextSecondary, 14.dp)
            }
        }
    }
}

/** Keeps the screen awake while this composable is shown (otherwise it dims after 15–30 s of no touch). */
@Composable
fun KeepScreenOn() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        var c: android.content.Context = ctx
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        val w = (c as? android.app.Activity)?.window
        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

/**
 * Flat tile: quiet fill, clear accent ring + smooth zoom on focus.
 * Works with touch, D-pad and long-press. [onFocused] / [focusRequester] let screens remember and restore the focused item.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Focusable(
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    zoom: Float = 1.05f,
    shape: Shape = RoundedCornerShape(Radius.small),
    onFocused: (() -> Unit)? = null,
    onBlurred: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val sc by focusScale(focused, zoom, 160)
    Column(
        modifier
            .scale(sc)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { val was = focused; focused = it.isFocused; if (it.isFocused) onFocused?.invoke() else if (was) onBlurred?.invoke() }
            .glass(shape, focused = focused, selected = selected)
            .remoteLongPress(onLongClick)
            // Screen readers (TalkBack) announce it as a button and say whether it is the selected tab / item.
            .semantics { this.selected = selected }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, role = Role.Button),
        content = content
    )
}

/** Colours of what stands in a [LightRow]: main text, secondary text, marks (progress, "now") and what went wrong. */
class RowInk(val text: Color, val sub: Color, val mark: Color, val alert: Color)

/**
 * Row of a list or menu: on TV quiet at rest and solid light under the remote, like the live channels, the settings and the
 * side menu; on touch screens a flat tile.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LightRow(
    onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null, content: @Composable RowScope.(RowInk) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val tv = LocalDevice.current.tv
    val fill = if (focused) Ink else if (selected) Accent.copy(alpha = 0.14f) else if (tv) Color.Transparent else GlassFill
    Row(
        modifier.fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(Radius.small)).background(fill)
            .remoteLongPress(onLongClick)
            .semantics { this.selected = selected }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, role = Role.Button)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) { content(if (focused) RowInk(Bg, Bg.copy(alpha = 0.72f), Bg, if (Ui.dark) Color(0xFFC62828) else Color(0xFFFF7B7B)) else RowInk(Ink, TextSecondary, Accent, Danger)) }
}

@Composable
fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(selected = selected, onClick = onClick, zoom = 1.06f) {
        Text(
            label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Accent else Ink,
            modifier = Modifier.padding(horizontal = 16.dp).heightIn(min = LocalDevice.current.control)
                .wrapContentHeight(Alignment.CenterVertically),
            maxLines = 1
        )
    }
}

@Composable
fun HealthDot(h: Health) {
    val c = when (h) { Health.Ok -> Ok; Health.Slow -> Warn; Health.Dead -> Danger; else -> Color.Transparent }
    if (h != Health.Unknown) Box(Modifier.size(8.dp).clip(CircleShape).background(c))
}

/** Returns a requester that grabs focus once if this card was the focused one when the user left the list. */
@Composable
fun rememberCardFocus(vm: AppViewModel, key: String): FocusRequester {
    val fr = remember { FocusRequester() }
    DisposableEffect(key) {
        vm.cardFocus[key] = fr
        onDispose { if (vm.cardFocus[key] === fr) vm.cardFocus.remove(key); vm.cardGone(key) }
    }
    return fr
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun LiveCard(vm: AppViewModel, ch: Channel, modifier: Modifier = Modifier, beside: () -> List<String> = { emptyList() }) {
    val d = LocalDevice.current
    val locked = vm.parental.needsPin(ch)
    val key = ch.url + ch.id
    val fr = rememberCardFocus(vm, key)
    Focusable(
        onClick = { vm.open(ch) }, onLongClick = { vm.channelMenu(ch) },
        onFocused = { vm.cardFocused(key, beside()) }, onBlurred = { vm.cardLeft(key) }, focusRequester = fr,
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = ch.name }, zoom = 1.04f,
        shape = RoundedCornerShape(Radius.poster)
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (ch.number > 0) "${ch.number}" else "", fontSize = 12.sp, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (ch.hasCatchup) Text("↺", fontSize = 12.sp, color = Accent)
                    if (locked) Text("🔒", fontSize = 12.sp)
                    HealthDot(vm.health.state(ch.url))
                }
            }
            Box(Modifier.fillMaxWidth().height(if (d.tv) 56.dp else 46.dp), contentAlignment = Alignment.Center) {
                // Same retry-once handling as the poster cards: a logo that failed on a flaky link is asked for again instead of staying empty.
                val chain = rememberImageChain(remember(ch.logo) { listOfNotNull(ch.logo).filter { it.isNotBlank() } })
                val req = chain.request()
                if (!chain.exhausted && req != null) AsyncImage(
                    model = req, contentDescription = null, contentScale = ContentScale.Fit,
                    onError = { chain.fail() }, modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                Text(
                    (if (ch.url in vm.favs) "★ " else "") + ch.name,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Ink
                )
            }
            val (now, _) = vm.nowNext(ch)
            Text(now?.title ?: " ", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Accent)
            if (now != null) {
                val pct = ((System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Hairline)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(pct).background(Accent))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    vm: AppViewModel,
    ch: Channel,
    modifier: Modifier = Modifier,
    focusKey: String = ch.url + ch.id,
    onFocusExtra: (() -> Unit)? = null,
    tmdbArt: TmdbArt? = null,   // clean TMDB backdrop + TMDB rating (used for the wide card)
    adaptive: Boolean = false,  // true = card follows the screen orientation: portrait poster (2:3) / landscape backdrop (16:9)
    rank: Int? = null,          // trending position: drawn inside the card, bottom-left
    badge: String? = null,      // small text chip, bottom-left (e.g. "Season 1, 2" on a finished series)
    badgeAccent: Boolean = false, // accent-coloured chip (e.g. a new episode)
    quiet: Boolean = false,       // TV home rows: clean picture; the name and rating show under the focused card only
    beside: () -> List<String> = { emptyList() }   // focus keys of the neighbouring cards
) {
    val progress = vm.historyByUrl[ch.url]?.progress ?: 0f
    val locked = vm.parental.needsPin(ch)
    LaunchedEffect(ch.url) { if (vm.store.tmdbKey.isNotBlank()) TmdbRatings.resolve(ch) }
    val fr = rememberCardFocus(vm, focusKey)
    var focused by remember { mutableStateOf(false) }
    val sc by focusScale(focused, 1.045f)
    val shape = RoundedCornerShape(Radius.poster)
    val d = LocalDevice.current
    val wide = adaptive && !d.portrait && kindOf(ch) != Kind.Live
    if (adaptive) LaunchedEffect(ch.url, tmdbArt?.image) { tmdbArt?.let { ArtStore.put(ch, backdrop = it.image) } }

    val tmdbOn = vm.store.tmdbKey.isNotBlank()
    // TMDB is the only source of the number when a key is set; the provider's own value is used only when there is no key at all.
    val rating = if (tmdbArt != null && (wide || !adaptive)) tmdbArt.rating else if (tmdbOn) TmdbRatings.get(ch.url) else ratingBadge(ch)
    Column(modifier.fillMaxWidth().semantics { contentDescription = ch.name }) {   // screen readers still announce a hidden title
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (wide || (!adaptive && tmdbArt != null)) 16f / 9f else 2f / 3f)
                .scale(sc)
                .focusRequester(fr)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) { vm.cardFocused(focusKey, beside()); onFocusExtra?.invoke() } else vm.cardLeft(focusKey)
                }
                .focusGlow(focused && d.tv, shape)
                .clip(shape)
                .background(SurfHigh)
                .semantics(mergeDescendants = true) { contentDescription = ch.name }   // screen readers announce the title
                .remoteLongPress { vm.channelMenu(ch) }
                .colorKeys(vm, ch)
                .combinedClickable(onClick = { vm.open(ch) }, onLongClick = { vm.channelMenu(ch) })
        ) {
            if (adaptive && kindOf(ch) != Kind.Live) {
                AdaptiveArtImage(vm, ch, landscape = wide, modifier = Modifier.fillMaxSize(), cropFallback = true, thumb = !d.tv)
            } else {
                val chain = rememberImageChain(remember(tmdbArt?.image, ch.logo) { listOfNotNull(tmdbArt?.image, ch.logo).filter { it.isNotBlank() }.distinct() })
                val req = chain.request()
                if (chain.exhausted || req == null) ArtPlaceholder(ch.name) else AsyncImage(
                    model = req, contentDescription = null,
                    onError = { chain.fail() },
                    contentScale = if (kindOf(ch) == Kind.Live) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (kindOf(ch) == Kind.Live) Modifier.padding(6.dp) else Modifier)
                )
            }
            if (focused && kindOf(ch) == Kind.Movie) CardPreview(vm, ch.url, locked)
            // Clean artwork: no title wordmark and no dark wash anywhere over the picture.
            if (!quiet) rating?.let { r -> RatingPill(r, Modifier.align(Alignment.TopEnd).padding(6.dp)) }
            Row(
                Modifier.align(Alignment.TopStart).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                if (ch.url in vm.favs) Text("★", fontSize = 12.sp, color = StarOnArt)
                if (locked) Text("🔒", fontSize = 12.sp)
            }
            vm.versionCounts[ch.url]?.takeIf { it > 1 && kindOf(ch) != Kind.Live }?.let { n ->
                MetaChip("×$n", modifier = Modifier.align(Alignment.BottomEnd).padding(start = 6.dp, end = 6.dp, bottom = if (progress > 0.02f) 9.dp else 6.dp))
            }
            badge?.let { MetaChip(it, fg = if (badgeAccent) Color(0xFF101522) else Color(0xFFE7E9F2), bg = if (badgeAccent) Accent else Color(0x26FFFFFF), modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, end = 6.dp, bottom = if (progress > 0.02f) 9.dp else 6.dp)) }
            if (progress > 0.02f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x99000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color.White))
                }
            }
            if (rank != null) {
                // Trend number: inside the card on the physical left (same in Arabic and English layouts).
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
                ) {
                    Box(Modifier.matchParentSize()) {
                        Text(
                            "$rank", fontSize = if (d.tv) 44.sp else 34.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false,
                            style = androidx.compose.ui.text.TextStyle(
                                color = Color.White,
                                shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.75f), androidx.compose.ui.geometry.Offset(0f, 3f), 10f)
                            ),
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 9.dp, bottom = 5.dp)
                        )
                    }
                }
            }
            if (focused) Box(Modifier.matchParentSize().focusRing(shape))
        }
        // Option "hide names under posters": movies and series only; live channels always keep their name.
        val hideName = vm.hidePosterTitles && kindOf(ch) != Kind.Live
        val name = if (vm.store.mergeVodDuplicates) ch.shownName else ch.name        // copies shown side by side need their tags
        if (quiet) CardCaption(name, listOfNotNull(rating?.let { "★ $it" }, ch.group.takeIf { it.isNotBlank() }).joinToString("  ·  "), focused && !hideName)
        else if (!hideName) Text(
            name,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontSize = if (d.tv) 13.sp else 12.sp, lineHeight = if (d.tv) 16.sp else 15.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = Ink,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 2.dp).heightIn(min = if (d.tv) 34.dp else 30.dp)
        )
    }
}

/** Two lines under a card in the TV home rows. The space is always kept, so nothing moves when the remote walks along the row. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun CardCaption(title: String, sub: String, visible: Boolean) {
    Column(Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp).height(42.dp)) {
        if (visible) {
            Text(title, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, fontSize = 13.sp, lineHeight = 19.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Compact rating badge used on posters and hero frames. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun RatingPill(rating: String, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCC05060A)).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("★", fontSize = 12.sp, color = StarOnArt)
        Spacer(Modifier.width(3.dp))
        Text(rating, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/** Small piece of metadata on a hero / detail frame. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MetaChip(
    text: String,
    fg: Color = Color(0xFFE7E9F2),
    bg: Color = Color(0x26FFFFFF),
    modifier: Modifier = Modifier
) {
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(7.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** [MetaChip] on a page or dialog, where the background follows the theme. */
@Composable
fun PageChip(text: String, tint: Color = TextSecondary) = MetaChip(text, fg = tint, bg = tint.copy(alpha = 0.14f))

/** Overlay used for the PIN pad, the context menu and the text prompt. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun GlassDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.ignoreHeldOk().softShadow(shape, 24.dp).clip(shape)
                .background(Surf).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** "7.5" for a valid 0–10 rating, null when missing or zero (no badge then). */
fun ratingBadge(c: Channel): String? {
    val v = c.rating?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: return null
    if (v <= 0.0 || v > 10.0) return null
    return "%.1f".format(java.util.Locale.US, v)
}


/**
 * Holding OK / Enter on a TV remote. Compose's long click only covers touch and mouse, so on a remote the held key (which the
 * system repeats) is turned into the long action once, and the release that follows is swallowed so it does not also click.
 */
fun Modifier.remoteLongPress(onLong: (() -> Unit)?): Modifier {
    if (onLong == null) return this
    return composed {
        var fired by remember { mutableStateOf(false) }
        onPreviewKeyEvent { e ->
            val k = e.nativeKeyEvent.keyCode
            if (k != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k != android.view.KeyEvent.KEYCODE_ENTER && k != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) return@onPreviewKeyEvent false
            when (e.type) {
                androidx.compose.ui.input.key.KeyEventType.KeyDown -> when {
                    fired -> true
                    e.nativeKeyEvent.repeatCount > 0 -> { fired = true; onLong(); true }
                    else -> false
                }
                androidx.compose.ui.input.key.KeyEventType.KeyUp -> if (fired) { fired = false; true } else false
                else -> false
            }
        }
    }
}


/**
 * For a menu opened by holding OK: the key is still down when the menu appears, and its repeats and its release would activate
 * the first button. Until the key is released (or pressed again fresh) OK / Enter events are swallowed.
 */
fun Modifier.ignoreHeldOk(): Modifier = composed {
    var armed by remember { mutableStateOf(false) }
    onPreviewKeyEvent { e ->
        val k = e.nativeKeyEvent.keyCode
        if (armed || (k != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k != android.view.KeyEvent.KEYCODE_ENTER && k != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)) return@onPreviewKeyEvent false
        when {
            e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp -> { armed = true; true }
            e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { armed = true; false }
            else -> true
        }
    }
}


/**
 * Remote colour buttons on the focused card: red = favourite, green = watch later (movies / series), yellow = hide,
 * blue = details (movies / series). Each one answers with a short message so the press is never silent.
 */
fun Modifier.colorKeys(vm: AppViewModel, ch: Channel): Modifier = onPreviewKeyEvent { e ->
    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent false
    val vod = kindOf(ch) != Kind.Live
    when (e.nativeKeyEvent.keyCode) {
        android.view.KeyEvent.KEYCODE_PROG_RED -> {
            val had = ch.url in vm.favs
            vm.toggleFav(ch); vm.say(vm.tx(if (had) R.string.fav_removed_msg else R.string.fav_added_msg)); true
        }
        android.view.KeyEvent.KEYCODE_PROG_GREEN -> if (vod) { vm.toggleLater(ch); true } else false
        android.view.KeyEvent.KEYCODE_PROG_YELLOW -> { vm.hideChannel(ch); true }
        android.view.KeyEvent.KEYCODE_PROG_BLUE -> if (vod) { vm.openDetail(ch); true } else false
        else -> false
    }
}

/**
 * Message for an empty screen, with the action(s) that get the viewer out of it.
 * The first action takes the remote's focus, so a TV user can act with a single OK press.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun EmptyState(message: String, vararg actions: Pair<String, () -> Unit>) {
    val first = remember { FocusRequester() }
    val tv = LocalDevice.current.tv
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            message, color = TextSecondary, fontSize = 16.sp, lineHeight = 22.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp)
        )
        if (actions.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                actions.forEachIndexed { i, (label, act) ->
                    MBtn(label, filled = i == 0, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier, onClick = act)
                }
            }
            LaunchedEffect(Unit) { if (tv) runCatching { first.requestFocus() } }
        }
    }
}
