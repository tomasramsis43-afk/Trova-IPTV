package com.nabd.tv

import android.util.LruCache

private val names = LruCache<String, String>(1000)

/** Name of a movie or series as the app writes it: without the provider's tags. The real name stays what lists, history and searches use. */
internal fun shownName(raw: String): String = names.get(raw) ?: HomeTitles.inApp(raw).also { names.put(raw, it) }

/** The same for any entry; channels and recordings keep their name as it is. */
internal val Channel.shownName: String get() = if (kindOf(this) == Kind.Live) name else shownName(name)
