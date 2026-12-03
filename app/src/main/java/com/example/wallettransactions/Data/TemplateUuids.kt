package com.example.wallettransactions.Data

import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.Locale
import java.util.UUID

/**
 * Детерминированные `uuid` повторов шаблона (openspec sync-operation-templates, design D2).
 *
 * Расписание включают на нескольких устройствах, и каждое создаёт повтор само. Чтобы копии
 * одного повтора схлопнулись в одну строку при синке, `uuid` операции считается от того, что
 * на всех устройствах одно и то же: `uuid` шаблона, момент повтора до минуты и `uuid` шага.
 * Сумма и комментарий в хеш **не входят**: иначе правка шаблона между повторами дала бы
 * другой `uuid` и видимый дубль.
 *
 * `uuid` шаблона и шага перед хешем нормализуются (нижний регистр, с дефисами): на телефонах
 * они бывают записаны и так, и так (см. `SyncEngine.localUuid`), а хеш от разных написаний
 * разошёлся бы между устройствами.
 */
object TemplateUuids {

    /** Пространство имён UUID v5 для повторов; менять нельзя — разойдутся `uuid` на устройствах. */
    private val NAMESPACE: UUID = UUID.fromString("3b1f6a52-8c0e-4d57-9a41-6f2d0c7e5b18")

    private val MOMENT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** `uuid` операции повтора шага [stepUuid] шаблона [templateUuid] в момент [at]. */
    @JvmStatic
    fun operation(templateUuid: String, at: LocalDateTime, stepUuid: String): String =
        v5(name(templateUuid, at, stepUuid)).toString()

    /** `uuid` связки «комиссия — основная проводка» у шага [stepUuid]. */
    @JvmStatic
    fun commissionLink(templateUuid: String, at: LocalDateTime, stepUuid: String): String =
        v5(name(templateUuid, at, stepUuid) + "|commission").toString()

    private fun name(templateUuid: String, at: LocalDateTime, stepUuid: String): String =
        normalize(templateUuid) + "|" + at.format(MOMENT) + "|" + normalize(stepUuid)

    /** Нижний регистр и канонические дефисы; не-uuid строка остаётся в нижнем регистре как есть. */
    @JvmStatic
    fun normalize(uuid: String): String {
        val plain = uuid.lowercase(Locale.ROOT).replace("-", "")
        if (plain.length != 32) return uuid.lowercase(Locale.ROOT)
        return plain.substring(0, 8) + "-" + plain.substring(8, 12) + "-" + plain.substring(12, 16) +
                "-" + plain.substring(16, 20) + "-" + plain.substring(20)
    }

    /** UUID по имени, версия 5 (SHA-1), RFC 4122. */
    private fun v5(name: String): UUID {
        val md = MessageDigest.getInstance("SHA-1")
        md.update(toBytes(NAMESPACE))
        md.update(name.toByteArray(Charsets.UTF_8))
        val h = md.digest()
        h[6] = ((h[6].toInt() and 0x0f) or 0x50).toByte()
        h[8] = ((h[8].toInt() and 0x3f) or 0x80).toByte()
        var msb = 0L
        var lsb = 0L
        for (i in 0 until 8) msb = (msb shl 8) or (h[i].toLong() and 0xff)
        for (i in 8 until 16) lsb = (lsb shl 8) or (h[i].toLong() and 0xff)
        return UUID(msb, lsb)
    }

    private fun toBytes(u: UUID): ByteArray {
        val b = ByteArray(16)
        for (i in 0 until 8) b[i] = (u.mostSignificantBits ushr (8 * (7 - i))).toByte()
        for (i in 0 until 8) b[8 + i] = (u.leastSignificantBits ushr (8 * (7 - i))).toByte()
        return b
    }
}
