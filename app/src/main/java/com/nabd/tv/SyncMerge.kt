package com.nabd.tv

/**
 * Merge of one set of items (favourites, hidden channels, ...) between two devices. Every change of an item is stamped with
 * (time, present?). The newest stamp wins, so a removal made on one device is applied on the other; on the same time "present"
 * wins. An item without a stamp (data from before stamps existed) counts as present since time 0; an item that a side neither
 * has nor has a stamp for gives no opinion. Returns the merged set and the stamps to keep (time-0 entries are not stored).
 */
object SyncMerge {
    fun merge(
        local: Set<String>, localStamps: Map<String, Pair<Long, Boolean>>,
        remote: Set<String>, remoteStamps: Map<String, Pair<Long, Boolean>>,
    ): Pair<Set<String>, Map<String, Pair<Long, Boolean>>> {
        val out = HashSet<String>()
        val stamps = LinkedHashMap<String, Pair<Long, Boolean>>()
        for (item in local + remote + localStamps.keys + remoteStamps.keys) {
            val l = localStamps[item] ?: if (item in local) 0L to true else null
            val r = remoteStamps[item] ?: if (item in remote) 0L to true else null
            val w = when {
                l == null -> r!!
                r == null -> l
                l.first != r.first -> if (l.first > r.first) l else r
                else -> if (l.second) l else r
            }
            if (w.second) out += item
            if (w.first > 0) stamps[item] = w
        }
        return out to stamps
    }
}
