package com.phonecleaner.ai.data

import org.json.JSONArray
import org.json.JSONObject

/** One thing the user wants Claude to do on the phone. */
data class Todo(
    val id: Long,
    val text: String,
    /** Ticked: Claude does it the next time the list is started. */
    val selected: Boolean = true,
    val status: Status = Status.NEW,
    /** What Claude reported about it. */
    val note: String = "",
) {
    enum class Status { NEW, RUNNING, DONE, PARTLY, FAILED }

    companion object {
        const val MAX_ITEMS = 50
        const val MAX_LENGTH = 1000

        fun toJson(list: List<Todo>): String = JSONArray().also { a ->
            list.forEach {
                a.put(JSONObject().put("id", it.id).put("text", it.text).put("selected", it.selected).put("status", it.status.name).put("note", it.note))
            }
        }.toString()

        fun fromJson(json: String?): List<Todo> = runCatching {
            val a = JSONArray(json.orEmpty())
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                val status = runCatching { Status.valueOf(o.getString("status")) }.getOrDefault(Status.NEW)
                // "Running" in the saved list means the app was closed in the middle of it.
                Todo(o.getLong("id"), o.getString("text"), o.getBoolean("selected"), if (status == Status.RUNNING) Status.PARTLY else status, o.optString("note"))
            }
        }.getOrDefault(emptyList())

        /** Adds one item per line, so a whole list can be pasted at once. Bullets and numbering are dropped. */
        fun add(list: List<Todo>, input: String): List<Todo> {
            var id = (list.maxOfOrNull { it.id } ?: 0L) + 1
            val new = input.lineSequence()
                .map { it.trim().replace(Regex("^([-*•–]|\\d{1,2}[.)])\\s+"), "").take(MAX_LENGTH) }
                .filter { it.isNotBlank() }
                .map { Todo(id++, it) }
            return (list + new).take(MAX_ITEMS)
        }
    }
}
