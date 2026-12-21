package com.nabd.tv

import org.json.JSONArray
import org.json.JSONObject

/** A form of a backup that ignores the order of keys and list items, to tell whether two devices really differ. */
object SyncCompare {
    fun canonical(json: String): String = form(JSONObject(json))

    private fun form(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().toList().sorted()
            .joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + form(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { form(v.get(it)) }.sorted().joinToString(",", "[", "]")
        is String -> JSONObject.quote(v)
        else -> v.toString()
    }
}
