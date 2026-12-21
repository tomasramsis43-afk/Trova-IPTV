package com.nabd.tv

import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Firestore listeners while the app is on screen, so a change made on another device arrives within seconds. */
object LiveSync {
    private var data: ListenerRegistration? = null
    private var sources: ListenerRegistration? = null
    private var watching = ""

    @Synchronized
    fun start(uid: String, docId: String, onData: () -> Unit, onSources: () -> Unit) {
        val target = "$uid/$docId"
        if (watching == target) return
        stop()
        val user = FirebaseFirestore.getInstance().collection("users").document(uid)
        // hasPendingWrites = the echo of this device's own upload.
        data = user.collection("data").document(docId).addSnapshotListener { snap, e ->
            if (e == null && snap != null && snap.exists() && !snap.metadata.hasPendingWrites()) onData()
        }
        sources = user.collection("sources").addSnapshotListener { snap, e ->
            if (e == null && snap != null && !snap.metadata.hasPendingWrites() && snap.documentChanges.isNotEmpty()) onSources()
        }
        watching = target
    }

    @Synchronized
    fun stop() {
        data?.remove(); sources?.remove()
        data = null; sources = null; watching = ""
    }
}

/** (Re)attaches the listeners to the open provider + profile; does nothing when signed out or in the background. */
fun AppViewModel.startLiveSync() {
    if (GoogleAuth.user() == null || !CloudSources.hasPassphrase(repo)) return
    val key = store.syncKey().takeIf { it.isNotEmpty() } ?: return
    viewModelScope.launch {
        // Key derivation is slow: off the main thread.
        val (uid, id) = withContext(Dispatchers.Default) {
            runCatching { CloudSources.accountKeys(repo).let { (u, k) -> u to SyncCrypto.docId(k, "data:$key") } }.getOrNull()
        } ?: return@launch
        if (!AppState.foreground || store.syncKey() != key) return@launch
        LiveSync.start(
            uid, id,
            onData = { viewModelScope.launch { syncData() } },
            onSources = { viewModelScope.launch { CloudSources.sync(repo) } },
        )
    }
}
