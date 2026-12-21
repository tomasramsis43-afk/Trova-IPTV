package com.nabd.tv

import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Account sync of the viewing data (favourites, watch history / continue watching, custom and pinned groups, language
 * preferences) of the open provider + profile, so the phone and the TV show the same things.
 *
 * One end-to-end encrypted document per provider + profile under users/{uid}/data/{docId}, sealed with the same key as the
 * sources (see [CloudSources] / [SyncCrypto]). The content is [Store.exportBackup]; the remote copy is merged in with
 * [Store.importBackup] (sets are united, the newest watch progress wins) and the merged result is uploaded again.
 *
 * Known limit: because sets are united, something removed from the favourites on one device can come back from another
 * device's copy until it is removed there too. Only the "main" profile has the same id on every device.
 */
object CloudData {
    private const val MAX_SEALED = 900_000          // keep in step with firestore.rules (a document may hold 1 MiB)
    private const val DEBOUNCE_MS = 8_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var pending: Job? = null
    @Volatile private var applying = false
    /** Called (on a background thread) after a pull changed this device's data, so the screens can refresh. */
    @Volatile var onChanged: ((key: String) -> Unit)? = null
    /** Why the last sync failed (null after a successful one); Settings shows it. */
    @Volatile var lastError: Throwable? = null

    class TooLarge : Exception("Viewing data is too large to sync")

    /** Pull, merge and push now. Returns true when the merge changed this device's data. */
    suspend fun sync(repo: Repo): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching { lock.withLock { syncLocked(repo) } }
            .onSuccess { lastError = null }
            .onFailure { lastError = it }
            .onFailure { if (it !is SyncCrypto.WrongKey && it !is CloudSources.NoPassphrase && it !is CloudSources.NotSignedIn) Diag.note("CloudData.sync", it) }
    }

    private suspend fun syncLocked(repo: Repo): Boolean {
        val store = repo.store
        val key = store.syncKey().takeIf { it.isNotEmpty() } ?: return false
        val (uid, keys) = CloudSources.accountKeys(repo)
        val id = SyncCrypto.docId(keys, "data:$key")
        val ref = FirebaseFirestore.getInstance().collection("users").document(uid).collection("data").document(id)

        var changed = false
        var remoteForm: String? = null
        val remote = ref.get().await().getString("data")
        if (remote != null) {
            val json = SyncCrypto.open(keys, remote, id)
            remoteForm = SyncCompare.canonical(json)
            val before = SyncCompare.canonical(store.exportBackup())
            if (store.syncKey() != key) return false            // the viewer switched provider / profile meanwhile
            applying = true
            try { store.importBackup(json, cloud = true) } finally { applying = false }
            changed = SyncCompare.canonical(store.exportBackup()) != before
            if (changed) onChanged?.invoke(key)
        }

        if (store.syncKey() != key) return changed
        val now = store.exportBackup()
        // Upload only a real difference, otherwise two listening devices would keep answering each other.
        if (SyncCompare.canonical(now) == remoteForm) return changed
        val sealed = SyncCrypto.seal(keys, now, id)
        if (sealed.length > MAX_SEALED) throw TooLarge()
        ref.set(mapOf("v" to 2L, "data" to sealed, "updatedAt" to System.currentTimeMillis())).await()
        return changed
    }

    /** Called when favourites / history change: uploads after a short quiet period (watch progress changes often). */
    fun pushLater(repo: Repo) {
        if (applying || GoogleAuth.user() == null || !CloudSources.hasPassphrase(repo)) return
        pending?.cancel()
        // Only the waiting is cancellable: a later change must not cut off an upload that already started.
        pending = scope.launch { delay(DEBOUNCE_MS); scope.launch { sync(repo) } }
    }

    /** Uploads right away if a change is waiting (the app is going to the background and may be killed). */
    fun flush(repo: Repo) {
        val p = pending ?: return
        if (!p.isActive) return
        p.cancel()
        if (GoogleAuth.user() != null && CloudSources.hasPassphrase(repo)) scope.launch { sync(repo) }
    }
}

/** Pulls and pushes the viewing data of the open provider; [CloudData.onChanged] refreshes the screens. */
suspend fun AppViewModel.syncData(): Boolean = CloudData.sync(repo).isSuccess

private const val RESUME_SYNC_GAP_MS = 60_000L
private var lastResumeSync = 0L

/** Pulls providers and viewing data when the app returns to the screen, so changes made on another device show up. */
fun AppViewModel.syncOnResume() {
    if (GoogleAuth.user() == null || !CloudSources.hasPassphrase(repo)) return
    val now = System.currentTimeMillis()
    if (now - lastResumeSync < RESUME_SYNC_GAP_MS) return
    lastResumeSync = now
    viewModelScope.launch {
        CloudSources.sync(repo).onSuccess { list ->
            if (repo.currentSourceId() == null) list.firstOrNull()?.let { switchSource(it) }
        }
        syncData()
    }
}

/** Same, in the background (app start, switching provider). */
internal fun AppViewModel.syncDataLater() {
    if (GoogleAuth.user() == null || !CloudSources.hasPassphrase(repo)) return
    viewModelScope.launch { syncData() }
}
