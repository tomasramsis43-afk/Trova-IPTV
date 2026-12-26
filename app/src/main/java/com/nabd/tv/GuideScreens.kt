package com.nabd.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import androidx.compose.foundation.lazy.rememberLazyListState
import coil.compose.AsyncImage

/* ───────── EPG guide: channels on the left, programmes of the selected channel on the right ───────── */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun GuideTab(vm: AppViewModel) {
    val channels = vm.guideChannels
    if (channels.isEmpty()) {
        Text(
            if (vm.loading) S(R.string.a_765cb680) else S(R.string.a_e70c23f6),
            color = TextSecondary, modifier = Modifier.padding(16.dp)
        )
        return
    }
    val sel = vm.guideChannel ?: channels.first()
    val selFr = remember { androidx.compose.ui.focus.FocusRequester() }
    val d = LocalDevice.current
    if (d.widthDp < 600) {
        // Phones: channel chips on top, programmes below.
        Column(Modifier.fillMaxSize()) {
            androidx.compose.foundation.lazy.LazyRow(
                state = vm.listState("guideChips"),
                horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(channels, key = { it.url + it.id }) { c ->
                    if (c.url == sel.url) EntryPoint(vm, "guide", selFr)
                    Focusable(selected = c.url == sel.url, focusRequester = if (c.url == sel.url) selFr else null, onClick = { vm.guideChannel = c }, onLongClick = { vm.channelMenu(c) }) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(model = c.logo, contentDescription = null, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(c.name, fontSize = 13.sp, color = if (c.url == sel.url) Accent else Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            ProgrammeList(vm, sel, Modifier.weight(1f))
        }
        return
    }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.width(d.sideList), state = vm.listState("guideChannels"),
            verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            items(channels, key = { it.url + it.id }) { c ->
                if (c.url == sel.url) EntryPoint(vm, "guide", selFr)
                LightRow(selected = c.url == sel.url, focusRequester = if (c.url == sel.url) selFr else null, onClick = { vm.guideChannel = c }, onLongClick = { vm.channelMenu(c) }) { ink ->
                    ChannelLogo(c, Modifier.size(width = 50.dp, height = 34.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(vm.nowNext(c).first?.title ?: "", fontSize = 13.sp, lineHeight = 19.sp, color = ink.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        ProgrammeList(vm, sel, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ProgrammeList(vm: AppViewModel, c: Channel, modifier: Modifier = Modifier) {
    val list = vm.epg[c.url] ?: emptyList()
    val now = System.currentTimeMillis()
    val state = rememberLazyListState()
    val firstCurrent = list.indexOfFirst { it.stop > now }.coerceAtLeast(0)
    LaunchedEffect(c.url) { runCatching { state.scrollToItem(firstCurrent) } }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (LocalDevice.current.tv) ChannelLogo(c, Modifier.size(width = 62.dp, height = 40.dp))
            Text(c.name, fontSize = if (LocalDevice.current.tv) 22.sp else 18.sp, fontWeight = FontWeight.ExtraBold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(list) { p ->
                val live = now in p.start until p.stop
                val past = p.stop <= now
                LightRow(selected = live, onClick = { programmeMenu(vm, c, p) }) { ink ->
                    Text("${hm(p.start)} - ${hm(p.stop)}", fontSize = 13.sp, color = if (live) ink.mark else ink.sub, maxLines = 1, modifier = Modifier.width(92.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (p.desc.isNotBlank()) Text(p.desc, fontSize = 13.sp, lineHeight = 19.sp, color = ink.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (live) Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).background(ink.sub.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxWidth(progShare(p, now)).fillMaxHeight().background(ink.mark))
                        }
                    }
                    if (live) Text(S(R.string.a_0740b975), color = ink.mark, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    else if (past && c.hasCatchup) Text(S(R.string.a_f7c96b71), color = ink.mark, fontSize = 12.sp)
                }
            }
        }
    }
}

private fun programmeMenu(vm: AppViewModel, c: Channel, p: Prog) {
    val now = System.currentTimeMillis()
    val items = ArrayList<Pair<String, () -> Unit>>()
    when {
        now in p.start until p.stop -> {
            items += S(R.string.a_384b0e23) to { vm.play(c, PlayMode.Live) }
            if (c.hasCatchup) items += S(R.string.a_e2994e5b) to { vm.playCatchup(c, p) }
        }
        p.stop <= now -> {
            if (c.hasCatchup) items += S(R.string.a_0eaeed11) to { vm.playCatchup(c, p) }
        }
        else -> {
            items += S(R.string.a_fa330f1d) to { vm.record(c, p) }
            items += S(R.string.a_fd96d689) to { vm.autoRecord(c, p) }
            items += S(R.string.a_40130fb7) to { vm.remind(c, p) }
        }
    }
    if (items.isEmpty()) { vm.say(S(R.string.a_80413480)); return }
    vm.menu = MenuRequest(p.title, items)
}

/* ───────── Recordings ───────── */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun RecordingsTab(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.refreshRecordings() }
    val list = vm.recordings.filter { it.status != RecStatus.Cancelled }.sortedByDescending { it.start }
    val recFr = remember { androidx.compose.ui.focus.FocusRequester() }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(S(R.string.x_rec_title, list.size), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
            MBtn(S(R.string.a_4309a75e), filled = false) { vm.refreshRecordings() }
        }
        if (list.isEmpty()) Text(S(R.string.a_c987fb4c), color = TextSecondary, modifier = Modifier.padding(top = 12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
            items(list, key = { it.id }) { r ->
                val label = when (r.status) {
                    RecStatus.Scheduled -> S(R.string.a_d4955673); RecStatus.Recording -> S(R.string.a_d060c27e)
                    RecStatus.Done -> S(R.string.a_e1c009bc); RecStatus.Failed -> S(R.string.a_9fa00bdb); RecStatus.Cancelled -> ""
                }
                if (r.id == list.first().id) EntryPoint(vm, "rec", recFr)
                LightRow(
                    focusRequester = if (r.id == list.first().id) recFr else null,
                    onClick = {
                        val items = ArrayList<Pair<String, () -> Unit>>()
                        if (r.status == RecStatus.Done && r.file != null) items += S(R.string.a_d8cd9b5d) to { vm.playRecording(r) }
                        if (r.status == RecStatus.Scheduled || r.status == RecStatus.Recording) items += S(R.string.a_e776b020) to { vm.cancelRecording(r) }
                        items += S(R.string.a_2d2bbdc2) to { vm.deleteRecording(r) }
                        vm.menu = MenuRequest(r.title, items)
                    }
                ) { ink ->
                    Column(Modifier.weight(1f)) {
                        Text(r.title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${r.channelName} · ${dayHm(r.start)}", fontSize = 13.sp, lineHeight = 19.sp, color = ink.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(label, color = if (r.status == RecStatus.Failed) ink.alert else ink.mark, fontSize = 13.sp)
                }
            }
        }
    }
}

/** Registers a composed item as the place the remote lands when entering this page from the top bar. */
@Composable
fun EntryPoint(vm: AppViewModel, key: String, fr: androidx.compose.ui.focus.FocusRequester) {
    DisposableEffect(key, fr) {
        vm.cardFocus[key] = fr; vm.firstKey = key
        onDispose { if (vm.cardFocus[key] === fr) vm.cardFocus.remove(key) }
    }
}
