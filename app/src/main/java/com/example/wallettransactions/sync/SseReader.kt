package com.example.wallettransactions.sync

import okio.BufferedSource
import java.io.IOException

/**
 * Разбор `text/event-stream` по мере прихода (openspec docs-answer-stream).
 * Без Android-классов и без знания о содержимом событий: их разбирает вызывающий.
 */
class SseReader(private val source: BufferedSource) {

    /** Событие: [id] пустой, если сервер его не прислал; [data] — строки `data` через `\n`. */
    class Event internal constructor(
        @JvmField val id: String,
        @JvmField val type: String,
        @JvmField val data: String
    )

    /**
     * Следующее событие; блокирует до его прихода. `null` — сервер закрыл поток.
     * Событие без завершающей пустой строки (поток оборван на середине) не отдаётся.
     */
    @Throws(IOException::class)
    fun next(): Event? {
        var id = ""
        var type = ""
        var data: StringBuilder? = null
        while (true) {
            val line = source.readUtf8Line() ?: return null
            if (line.isEmpty()) {
                val body = data
                if (body != null) return Event(id, type.ifEmpty { "message" }, body.toString())
                type = "" // пустая строка после пульса `: ping`
                continue
            }
            if (line[0] == ':') continue
            val colon = line.indexOf(':')
            val field = if (colon < 0) line else line.substring(0, colon)
            val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
            when (field) {
                "id" -> id = value
                "event" -> type = value
                "data" -> {
                    val body = data
                    if (body == null) data = StringBuilder(value) else body.append('\n').append(value)
                }
            }
        }
    }
}
