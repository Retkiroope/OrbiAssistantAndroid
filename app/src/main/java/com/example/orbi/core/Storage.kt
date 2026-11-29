package com.example.orbi.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class ChatStore(private val file: File) {
    fun load(): List<Chat> = runCatching {
        if (!file.isFile) return emptyList()
        val arr = JSONArray(file.readText(Charsets.UTF_8))
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val turnsArr = obj.optJSONArray("turns") ?: JSONArray()
                val turns = buildList {
                    for (j in 0 until turnsArr.length()) {
                        val t = turnsArr.optJSONObject(j) ?: continue
                        val stepsArr = t.optJSONArray("steps")
                        val steps = buildList {
                            if (stepsArr != null) {
                                for (k in 0 until stepsArr.length()) {
                                    val s = stepsArr.optString(k).trim()
                                    if (s.isNotEmpty()) add(s)
                                }
                            }
                        }
                        val attArr = t.optJSONArray("attachments")
                        val attachments = buildList {
                            if (attArr != null) {
                                for (k in 0 until attArr.length()) {
                                    val a = attArr.optJSONObject(k) ?: continue
                                    val name = a.optString("name").trim()
                                    val mime = a.optString("mimeType").trim()
                                    if (name.isNotEmpty() && mime.isNotEmpty()) {
                                        add(
                                            PromptAttachment(
                                                id = a.optString("id").ifBlank { UUID.randomUUID().toString() },
                                                name = name,
                                                mimeType = mime,
                                                sizeBytes = a.optLong("sizeBytes", 0L),
                                                localPath = a.optString("localPath").takeIf { it.isNotBlank() && it != "null" },
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        add(
                            Turn(
                                id = t.optString("id").ifBlank { UUID.randomUUID().toString() },
                                role = t.optString("role"),
                                text = t.optString("text"),
                                model = t.optString("model").takeIf { it.isNotBlank() && it != "null" },
                                spoken = t.optBoolean("spoken", false),
                                timestamp = t.optLong("timestamp", obj.optLong("updated")),
                                thinking = t.optString("thinking").takeIf { it.isNotBlank() && it != "null" },
                                steps = steps,
                                attachments = attachments,
                            )
                        )
                    }
                }
                add(
                    Chat(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        updated = obj.optLong("updated"),
                        turns = turns,
                        providerId = obj.optString("providerId").takeIf { it.isNotBlank() && it != "null" },
                        modelId = obj.optString("modelId").takeIf { it.isNotBlank() && it != "null" },
                    )
                )
            }
        }
    }.getOrElse { emptyList() }

    fun save(chat: Chat) {
        val clean = chat.copy(turns = chat.turns.filter { it.role != "note" })
        if (clean.turns.isEmpty()) return
        val all = (listOf(clean) + load().filter { it.id != chat.id })
            .sortedByDescending { it.updated }
            .take(KEEP)
        write(all)
    }

    fun delete(id: String) = write(load().filter { it.id != id })

    private fun write(chats: List<Chat>) {
        val root = JSONArray()
        for (c in chats) {
            val turnsArr = JSONArray()
            for (t in c.turns) {
                turnsArr.put(JSONObject().apply {
                    put("id", t.id)
                    put("role", t.role)
                    put("text", t.text)
                    t.model?.let { put("model", it) }
                    put("spoken", t.spoken)
                    put("timestamp", t.timestamp)
                    t.thinking?.takeIf { it.isNotBlank() }?.let { put("thinking", it) }
                    if (t.steps.isNotEmpty()) {
                        put("steps", JSONArray().apply { t.steps.forEach { put(it) } })
                    }
                    if (t.attachments.isNotEmpty()) {
                        put(
                            "attachments",
                            JSONArray().apply {
                                t.attachments.forEach { a ->
                                    put(
                                        JSONObject().apply {
                                            put("id", a.id)
                                            put("name", a.name)
                                            put("mimeType", a.mimeType)
                                            put("sizeBytes", a.sizeBytes)
                                            a.localPath?.let { put("localPath", it) }
                                        }
                                    )
                                }
                            }
                        )
                    }
                })
            }
            root.put(JSONObject().apply {
                put("id", c.id)
                put("title", c.title)
                put("updated", c.updated)
                put("turns", turnsArr)
                c.providerId?.takeIf { it.isNotBlank() }?.let { put("providerId", it) }
                c.modelId?.takeIf { it.isNotBlank() }?.let { put("modelId", it) }
            })
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        const val KEEP = 50
        const val IDLE_RESET_MS = 2L * 60 * 60 * 1000

        fun title(firstUserText: String): String {
            val t = firstUserText.trim().replace(Regex("\\s+"), " ")
            return if (t.length <= 48) t else t.take(47).trimEnd() + "…"
        }

        fun isStale(chat: Chat, now: Long): Boolean = now - chat.updated > IDLE_RESET_MS
    }
}

class NoteStore(private val file: File) {
    fun all(): List<String> = runCatching {
        if (!file.isFile) return emptyList()
        val arr = JSONArray(file.readText(Charsets.UTF_8))
        buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }.getOrElse { emptyList() }

    fun add(fact: String): String {
        val f = fact.trim()
        if (f.isEmpty()) return "Nothing to remember."
        val notes = all()
        if (notes.any { it.equals(f, ignoreCase = true) }) return "Already saved."
        persist(notes + f)
        return "Saved: $f"
    }

    fun remove(index: Int) {
        val list = all().toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            persist(list)
        }
    }

    private fun persist(notes: List<String>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray().apply { notes.forEach { put(it) } }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
