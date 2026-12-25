package com.nabd.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The app's own categories: icons on top of the panel instead of rows. */
private fun shortcutIcon(g: String): Ic? = when (g) {
    GROUP_ALL -> Ic.Grid
    GROUP_FAV -> Ic.Star
    GROUP_NEW -> Ic.Spark
    GROUP_CONT -> Ic.Resume
    GROUP_RECENT -> Ic.Clock
    else -> null
}

/** Name without the symbol in front of it ("★ Favorites"): the icon already says it. */
private fun plainLabel(vm: AppViewModel, g: String) =
    if (shortcutIcon(g) == null) vm.groupLabel(g) else vm.groupLabel(g).dropWhile { !it.isLetterOrDigit() }

/**
 * Categories of Live, Movies and Series on wide screens: one glass panel in the style of the side menu. The app's own
 * categories are icons on top, with a line under them that names the one the remote is on (else the open category and its
 * [shown] titles); the provider's categories are rounded rows with their number of titles. [current] is the open category
 * and [title] its name; [entry] is attached to it, for a panel that opens under the remote.
 */
@Composable
internal fun GroupPanel(
    vm: AppViewModel, d: Device, shown: Int, modifier: Modifier = Modifier, current: String = vm.group,
    title: String = plainLabel(vm, current), entry: FocusRequester? = null, onPick: (String) -> Unit = { vm.group = it }
) {
    val (shortcuts, rows) = vm.groups.partition { shortcutIcon(it) != null }
    var under by remember(vm.tab) { mutableStateOf<String?>(null) }     // shortcut under the remote
    val list = vm.listState("groups:" + vm.tab.name)
    val start = if (current in vm.groups) current else shortcuts.firstOrNull()
    fun entryFor(g: String): Modifier = if (entry != null && g == start) Modifier.focusRequester(entry) else Modifier
    LaunchedEffect(entry) { if (entry != null) rows.indexOf(current).takeIf { it >= 0 }?.let { list.scrollToItem((it - 2).coerceAtLeast(0)) } }
    Column(modifier.glassCapsule(RoundedCornerShape(28.dp)).padding(horizontal = 8.dp)) {
        Row(
            Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(if (Ui.dark) Bg.copy(alpha = 0.35f) else SurfHigh).padding(5.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            shortcuts.forEach { g ->
                ShortcutItem(shortcutIcon(g) ?: Ic.Grid, plainLabel(vm, g), current == g, entryFor(g), { on -> if (on) under = g else if (under == g) under = null }) { onPick(g) }
            }
        }
        val named = under ?: current
        Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (named == current) title else plainLabel(vm, named), Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (named == current) Accent else Ink
            )
            if (named == current && shown > 0) Text("$shown", fontSize = 12.sp, color = TextSecondary)
        }
        LazyColumn(
            Modifier.weight(1f).clip(RoundedCornerShape(20.dp)), state = list,
            verticalArrangement = Arrangement.spacedBy(3.dp), contentPadding = PaddingValues(bottom = 10.dp)
        ) {
            items(rows, key = { it }) { g -> GroupRow(vm, g, d, current == g, entryFor(g)) { onPick(g) } }
            if (vm.tab == Tab.Live) item(key = "multi-view") {
                Spacer(Modifier.height(10.dp))
                MBtn(tr(R.string.multi_view_btn, vm.multi.size), filled = false, modifier = Modifier.fillMaxWidth()) { vm.openMulti() }
            }
        }
    }
}

@Composable
private fun ShortcutItem(ic: Ic, label: String, selected: Boolean, modifier: Modifier, onFocus: (Boolean) -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.size(38.dp)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .pill(CircleShape, focused, selected, label, onClick),
        contentAlignment = Alignment.Center
    ) { NIcon(ic, if (focused) Bg else if (selected) Accent else TextSecondary, 20.dp) }
}

@Composable
private fun GroupRow(vm: AppViewModel, g: String, d: Device, sel: Boolean, modifier: Modifier, onPick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val label = vm.groupLabel(g)
    Row(
        modifier.fillMaxWidth().height(if (d.tv) 40.dp else 46.dp)
            .onFocusChanged { focused = it.isFocused }
            .remoteLongPress { vm.groupMenu(g) }
            .pill(RoundedCornerShape(50), focused, sel, null, onPick, { vm.groupMenu(g) })
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            label, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (focused || sel) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) Bg else if (sel) Accent else Ink
        )
        vm.groupCounts[g]?.let { n ->
            Text("$n", fontSize = 12.sp, maxLines = 1, color = if (focused) Bg.copy(alpha = 0.7f) else if (sel) Accent else TextSecondary)
        }
    }
}

/** Solid light under the remote, tinted while open: the two are never mistaken for each other. */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.pill(
    shape: RoundedCornerShape, focused: Boolean, selected: Boolean, label: String?, onClick: () -> Unit, onLongClick: (() -> Unit)? = null
): Modifier = this
    .clip(shape)
    .background(if (focused) Ink else if (selected) Accent.copy(alpha = 0.20f) else Color.Transparent)
    .semantics { this.selected = selected; if (label != null) contentDescription = label }
    .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
