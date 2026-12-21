package com.nabd.tv

import android.app.Activity
import androidx.lifecycle.viewModelScope
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnCompleteListener { t ->
        if (t.isSuccessful) c.resume(t.result)
        else c.resumeWithException(t.exception ?: IllegalStateException("Task failed"))
    }
}

/**
 * The viewer's saved sources, mirrored to Firestore under users/{uid}/sources/{docId}, end-to-end encrypted.
 *
 * Each document is { v: 2, data: <AES-GCM blob>, updatedAt }. The key comes from a sync passphrase that never leaves the
 * device (see [SyncCrypto]), so the Firebase project only ever holds ciphertext. Documents written by the first version
 * (plain fields, password included) are read once, re-uploaded encrypted and deleted.
 * Firestore rules (firestore.rules) only let the signed-in owner touch that path, and only in the encrypted shape.
 */
object CloudSources {
    class NotSignedIn : Exception("Not signed in")
    class NoPassphrase : Exception("No sync passphrase on this device")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private const val PASS_PREF = "sync_pass"

    @Volatile private var cached: Triple<String, String, SyncCrypto.Keys>? = null

    private fun col(uid: String): CollectionReference =
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("sources")

    /* ── passphrase (kept on the device only, encrypted with the device key) ── */

    /** Sync needs only a signed-in account. */
    fun ready(): Boolean = GoogleAuth.user() != null

    /** The passphrase older versions used; kept only until the account's data is moved to the account key. */

    private fun passphrase(repo: Repo): String? =
        passPref(repo)?.let { repo.prefs.getString(it, null) }?.let { Secret.decOrNull(it) }?.takeIf { it.isNotEmpty() }

    /** One saved passphrase per account, so signing out and back in does not ask again. */
    private fun passPref(repo: Repo): String? {
        val uid = GoogleAuth.user()?.uid ?: return null
        val key = PASS_PREF + "_" + uid
        repo.prefs.getString(PASS_PREF, null)?.let { old ->        // saved by an older version
            repo.prefs.edit().putString(key, old).remove(PASS_PREF).apply()
        }
        return key
    }

    fun setPassphrase(repo: Repo, p: String) {
        val e = Secret.encOrNull(p) ?: throw Secret.SecretException("Could not protect the sync passphrase")
        val key = passPref(repo) ?: throw NotSignedIn()
        repo.prefs.edit().putString(key, e).apply()
        cached = null
    }

    fun clearPassphrase(repo: Repo) {
        passPref(repo)?.let { repo.prefs.edit().remove(it).apply() }
        cached = null
    }

    private fun autoKeys(uid: String): SyncCrypto.Keys = keys(uid, "trova-auto-v1:$uid")

    private fun keys(uid: String, pass: String): SyncCrypto.Keys {
        cached?.let { (u, p, k) -> if (u == uid && p == pass) return k }
        return SyncCrypto.derive(pass, uid).also { cached = Triple(uid, pass, it) }
    }

    /** The signed-in account id and its encryption keys; shared with [CloudData]. Throws [NotSignedIn]. */
    internal fun accountKeys(): Pair<String, SyncCrypto.Keys> {
        val uid = GoogleAuth.user()?.uid ?: throw NotSignedIn()
        return uid to autoKeys(uid)
    }

    internal suspend fun ensureMigrated(repo: Repo) = lock.withLock { migrate(repo) }

    /**
     * Moves documents sealed with an old passphrase to the account key. Throws [NoPassphrase] when the account only has
     * such documents and this device does not know the passphrase.
     */
    private suspend fun migrate(repo: Repo) {
        val uid = GoogleAuth.user()?.uid ?: throw NotSignedIn()
        val auto = autoKeys(uid)
        val c = col(uid)
        var readable = 0
        val locked = mutableListOf<Pair<String, String>>()
        for (d in c.get().await().documents) {
            val data = d.getString("data") ?: continue
            try { SyncCrypto.open(auto, data, d.id); readable++ } catch (_: SyncCrypto.WrongKey) { locked += d.id to data }
        }
        if (locked.isEmpty()) return
        val pass = passphrase(repo) ?: if (readable > 0) return else throw NoPassphrase()
        val old = keys(uid, pass)
        val opened = locked.mapNotNull { (id, data) ->
            try { SourceSync.fromPayload(SyncCrypto.open(old, data, id))?.let { id to it } } catch (_: SyncCrypto.WrongKey) { null }
        }
        if (opened.isEmpty()) { if (readable > 0) return else throw SyncCrypto.WrongKey() }

        // Viewing data first: if this is interrupted, the old source documents are still there to retry from.
        val dataCol = FirebaseFirestore.getInstance().collection("users").document(uid).collection("data")
        val suffixes = listOf("main") + repo.store.profiles().filter { it.id != "main" }.map { "name:" + it.name.trim().lowercase() }
        for ((_, src) in opened) for (suffix in suffixes) {
            val name = "data:${src.id}:$suffix"
            val oldId = SyncCrypto.docId(old, name)
            val sealed = dataCol.document(oldId).get().await().getString("data") ?: continue
            val plain = try { SyncCrypto.open(old, sealed, oldId) } catch (_: SyncCrypto.WrongKey) { continue }
            val newId = SyncCrypto.docId(auto, name)
            if (!dataCol.document(newId).get().await().exists()) {
                dataCol.document(newId).set(mapOf("v" to 2L, "data" to SyncCrypto.seal(auto, plain, newId), "updatedAt" to System.currentTimeMillis())).await()
            }
            dataCol.document(oldId).delete().await()
        }
        for ((oldId, src) in opened) {
            val newId = SyncCrypto.docId(auto, src.id)
            val there = c.document(newId).get().await().getLong("updatedAt")
            if (there == null || there < src.updatedAt) {
                c.document(newId).set(mapOf("v" to 2L, "data" to SyncCrypto.seal(auto, SourceSync.toPayload(src), newId), "updatedAt" to src.updatedAt)).await()
            }
            c.document(oldId).delete().await()
        }
        clearPassphrase(repo)
    }

    /* ── sync ── */

    /** Pulls, merges (newest change wins, deletions are kept), and uploads what changed. Returns the merged list. */
    suspend fun sync(repo: Repo): Result<List<SavedSource>> = withContext(Dispatchers.IO) {
        runCatching { lock.withLock { syncLocked(repo) } }
            .onFailure { if (it !is SyncCrypto.WrongKey && it !is NoPassphrase && it !is NotSignedIn) Diag.note("CloudSources.sync", it) }
    }

    private suspend fun syncLocked(repo: Repo): List<SavedSource> {
        val uid = GoogleAuth.user()?.uid ?: throw NotSignedIn()
        migrate(repo)
        val keys = autoKeys(uid)
        val c = col(uid)
        val docs = c.get().await().documents

        val remote = mutableMapOf<String, SavedSource>()       // by local source id
        val legacy = mutableListOf<String>()                    // plain v1 documents to remove after re-upload
        var opened = 0
        var unreadable = 0
        for (d in docs) {
            val data = d.getString("data")
            if (data == null) { legacyDoc(d)?.let { remote.putIfAbsent(it.id, it) }; legacy += d.id; continue }
            try {
                SourceSync.fromPayload(SyncCrypto.open(keys, data, d.id))?.let { remote[it.id] = it; opened++ }
            } catch (_: SyncCrypto.WrongKey) { unreadable++ }
        }
        // Nothing opens with this passphrase: it is not the one the account uses. Change nothing, locally or remotely.
        if (unreadable > 0 && opened == 0) throw SyncCrypto.WrongKey()

        val gone = repo.deletedSourceIds()
        val local = repo.savedSources()
        val merged = SourceSync.merge(local, remote.values.toList(), gone)
        if (merged != local) repo.writeSources(merged)

        for (s in merged) {
            val r = remote[s.id]
            // Upload only what is newer here: copies with the same time must not overwrite each other back and forth.
            if (r != null && r.updatedAt >= s.updatedAt && s.id !in legacy) continue
            val id = SyncCrypto.docId(keys, s.id)
            c.document(id).set(mapOf("v" to 2L, "data" to SyncCrypto.seal(keys, SourceSync.toPayload(s), id), "updatedAt" to s.updatedAt)).await()
        }
        for (id in gone) c.document(SyncCrypto.docId(keys, id)).delete().await()
        for (id in legacy) c.document(id).delete().await()
        repo.clearDeletedSourceIds(gone)
        return merged
    }

    /** A document written by the first (unencrypted) version of the sync. */
    private fun legacyDoc(d: DocumentSnapshot): SavedSource? {
        val kind = d.getString("kind")?.takeIf { it == "xtream" || it == "m3u" } ?: return null
        val addr = d.getString("address")?.takeIf { it.isNotBlank() } ?: return null
        return SavedSource(
            d.id, d.getString("name") ?: addr, kind, addr, d.getString("user") ?: "", d.getString("pass") ?: "",
            d.getString("icon") ?: "", (d.getLong("color") ?: 0L).toInt().coerceIn(0, SOURCE_DOTS.size - 1), d.getLong("updatedAt") ?: 0L
        )
    }

    /** Background sync after a local change; does nothing when signed out. */
    fun pushLater(repo: Repo) {
        if (!ready()) return
        scope.launch { sync(repo) }
    }
}

/* ───────── view-model side: sign-in, passphrase prompts, messages ───────── */

/** Google sign-in, then the encrypted sync. The first time on a device the viewer is asked for the sync passphrase. */
suspend fun AppViewModel.signInWithGoogleAndSync(activity: Activity): Boolean {
    if (GoogleAuth.signIn(activity).isFailure) { say(tx(R.string.gauth_failed)); return false }
    account = GoogleAuth.user()?.uid
    syncAccount()
    return true
}

suspend fun AppViewModel.signOutGoogle(activity: Activity) {
    LiveSync.stop()
    // Upload the latest changes before leaving; do not hang when offline.
    withTimeoutOrNull(8_000) {
        CloudSources.sync(repo)
        CloudData.sync(repo)
    }
    GoogleAuth.signOut(activity)
    account = null
}

/** Asked only for accounts whose data an older version saved with a passphrase, to move it once. */
fun AppViewModel.askSyncPassphrase() {
    prompt = PromptRequest(
        tx(R.string.sync_pass_title), "", secret = true, hint = tx(R.string.sync_pass_old_hint)
    ) { raw ->
        val p = raw.trim()
        if (p.isNotEmpty()) viewModelScope.launch {
            runCatching { CloudSources.setPassphrase(repo, p) }
                .onSuccess { syncAccount() }
                .onFailure { say(tx(R.string.sync_failed)) }
        }
    }
}

/** Runs the sync now and tells the viewer how it went. On a fresh device the first synced provider is opened. */
suspend fun AppViewModel.syncAccount(): Boolean {
    syncBusy = true
    val r = try { CloudSources.sync(repo) } finally { syncBusy = false }
    r.onSuccess { list ->
        if (repo.currentSourceId() == null) list.firstOrNull()?.let { switchSource(it) }
        val data = CloudData.sync(repo)  // favourites, history and groups of the open provider
        startLiveSync()
        val failed = data.exceptionOrNull()
        say(if (failed == null) tx(R.string.sync_done, list.size) else tx(R.string.sync_data_failed, syncErrorText(failed)))
    }.onFailure { reportSyncFailure(it) }
    return r.isSuccess && CloudData.lastError == null
}

private fun AppViewModel.reportSyncFailure(e: Throwable) = when (e) {
    is SyncCrypto.WrongKey -> { CloudSources.clearPassphrase(repo); say(tx(R.string.sync_wrong_pass)) }
    is CloudSources.NoPassphrase -> askSyncPassphrase()
    is CloudSources.NotSignedIn -> say(tx(R.string.gauth_failed))
    else -> say(syncErrorText(e))
}

/** A sync failure in words the viewer can act on. */
fun AppViewModel.syncErrorText(e: Throwable): String = when {
    e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> tx(R.string.sync_err_rules)
    e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.UNAVAILABLE -> tx(R.string.sync_failed)
    e is CloudData.TooLarge -> tx(R.string.sync_err_size)
    e is SyncCrypto.WrongKey -> tx(R.string.sync_wrong_pass)
    else -> tx(R.string.sync_failed) + " (" + (e.message ?: e.javaClass.simpleName).take(120) + ")"
}
