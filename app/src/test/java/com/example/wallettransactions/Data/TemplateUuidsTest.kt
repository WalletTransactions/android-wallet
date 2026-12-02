package com.example.wallettransactions.Data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID

/** Детерминированный uuid повтора (openspec sync-operation-templates, design D2). */
class TemplateUuidsTest {

    private val template = "11111111-2222-4333-8444-555555555555"
    private val step = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
    private val at = LocalDateTime.of(2026, 12, 5, 9, 30)

    @Test
    fun sameInput_sameUuid() {
        assertEquals(TemplateUuids.operation(template, at, step), TemplateUuids.operation(template, at, step))
    }

    @Test
    fun resultIsVersion5Uuid() {
        val u = UUID.fromString(TemplateUuids.operation(template, at, step))
        assertEquals(5, u.version())
        assertEquals(2, u.variant())
    }

    @Test
    fun dashedAndPlainAndUpperCaseUuids_giveSameResult() {
        val plainTemplate = template.replace("-", "")
        val upperStep = step.uppercase()
        assertEquals(
            TemplateUuids.operation(template, at, step),
            TemplateUuids.operation(plainTemplate, at, upperStep)
        )
    }

    @Test
    fun secondsOfMomentAreIgnored_minuteMatters() {
        assertEquals(
            TemplateUuids.operation(template, at, step),
            TemplateUuids.operation(template, at.withSecond(40), step)
        )
        assertNotEquals(
            TemplateUuids.operation(template, at, step),
            TemplateUuids.operation(template, at.plusMinutes(1), step)
        )
    }

    @Test
    fun otherTemplateOrStep_otherUuid() {
        val base = TemplateUuids.operation(template, at, step)
        assertNotEquals(base, TemplateUuids.operation("99999999-2222-4333-8444-555555555555", at, step))
        assertNotEquals(base, TemplateUuids.operation(template, at, "bbbbbbbb-bbbb-4ccc-8ddd-eeeeeeeeeeee"))
    }

    @Test
    fun commissionLink_differsFromOperation_andIsStable() {
        val link = TemplateUuids.commissionLink(template, at, step)
        assertNotEquals(TemplateUuids.operation(template, at, step), link)
        assertEquals(link, TemplateUuids.commissionLink(template.replace("-", ""), at, step))
    }

    /**
     * Значения закреплены и сверены независимой реализацией (python `uuid.uuid5` с тем же
     * пространством имён): изменение алгоритма разведёт uuid устройств разных версий приложения.
     */
    @Test
    fun knownVectors_areStable() {
        assertEquals("3ff50e26-e33b-5ff2-8d97-018cd8cab1d8", TemplateUuids.operation(template, at, step))
        assertEquals("4ded02be-600a-5ae0-93f3-ac882290e5ef", TemplateUuids.commissionLink(template, at, step))
    }
}
