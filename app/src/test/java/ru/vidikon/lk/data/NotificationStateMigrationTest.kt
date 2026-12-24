package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Перенос старого состояния уведомлений в ключи профиля. */
class NotificationStateMigrationTest {
    private val globalKeys = NotificationStateStore.LEGACY_GLOBAL_KEYS

    @Test
    fun `legacy profile keeps its own state`() {
        // Воркер без профилей создаёт хранилище с id «legacy». Его собственные
        // ключи «@legacy» — это уже целевое состояние, а не источник миграции.
        val snapshot = mapOf<String, Any?>(
            "payment_baseline_ready@legacy" to true,
            "seen_payments@legacy" to setOf("id:1", "id:2"),
            "last_balance_check_at@legacy" to 1_000L,
            "balance_notified_cycle@legacy" to "2026-12",
        )

        val plan = legacyMigrationPlan(snapshot, "legacy", globalKeys)

        assertNull(plan)
    }

    @Test
    fun `legacy profile absorbs global keys without dropping its own`() {
        val snapshot = mapOf<String, Any?>(
            "payment_baseline_ready@legacy" to true,
            "seen_payments@legacy" to setOf("id:2"),
            // Глобальные ключи версии без профилей.
            "payment_baseline_ready" to false,
            "seen_payments" to setOf("id:1"),
            "last_payment_check_at" to 500L,
        )

        val plan = legacyMigrationPlan(snapshot, "legacy", globalKeys)!!

        // Запись воркера новее: собственное состояние не перезаписывается,
        // недостающий ключ переносится из глобального состояния.
        assertEquals(
            mapOf<String, Any>("last_payment_check_at@legacy" to 500L),
            plan.writes,
        )
        assertEquals(
            setOf("payment_baseline_ready", "seen_payments", "last_payment_check_at"),
            plan.removals,
        )
        // Ни один ключ «@legacy» не должен удаляться.
        assertTrue(plan.removals.none { it.endsWith("@legacy") })
    }

    @Test
    fun `real profile takes over both legacy layers`() {
        val snapshot = mapOf<String, Any?>(
            "payment_baseline_ready@legacy" to true,
            "seen_payments@legacy" to setOf("id:1"),
            "last_balance_check_at" to 900L,
        )

        val plan = legacyMigrationPlan(snapshot, "profile-1", globalKeys)!!

        assertEquals(
            mapOf<String, Any>(
                "payment_baseline_ready@profile-1" to true,
                "seen_payments@profile-1" to setOf("id:1"),
                "last_balance_check_at@profile-1" to 900L,
            ),
            plan.writes,
        )
        assertEquals(
            setOf(
                "payment_baseline_ready@legacy",
                "seen_payments@legacy",
                "last_balance_check_at",
            ),
            plan.removals,
        )
    }

    @Test
    fun `real profile prefers worker state over global`() {
        val snapshot = mapOf<String, Any?>(
            "seen_payments@legacy" to setOf("id:2"),
            "seen_payments" to setOf("id:1"),
        )

        val plan = legacyMigrationPlan(snapshot, "profile-1", globalKeys)!!

        assertEquals(
            mapOf<String, Any>("seen_payments@profile-1" to setOf("id:2")),
            plan.writes,
        )
        assertEquals(setOf("seen_payments@legacy", "seen_payments"), plan.removals)
    }

    @Test
    fun `real profile keeps its newer state and only removes old sources`() {
        val snapshot = mapOf<String, Any?>(
            "seen_payments@profile-1" to setOf("id:9"),
            "seen_payments@legacy" to setOf("id:2"),
            "seen_payments" to setOf("id:1"),
        )

        val plan = legacyMigrationPlan(snapshot, "profile-1", globalKeys)!!

        assertTrue(plan.writes.isEmpty())
        assertEquals(setOf("seen_payments@legacy", "seen_payments"), plan.removals)
    }

    @Test
    fun `returns null when there is nothing to migrate`() {
        val snapshot = mapOf<String, Any?>(
            "seen_payments@profile-1" to setOf("id:9"),
            "last_post_id" to 10,
            "battery_request_shown" to true,
        )

        assertNull(legacyMigrationPlan(snapshot, "profile-1", globalKeys))
        assertNull(legacyMigrationPlan(emptyMap(), "profile-1", globalKeys))
    }

    @Test
    fun `migration never touches keys of other profiles`() {
        val snapshot = mapOf<String, Any?>(
            "seen_payments@other" to setOf("id:5"),
            "seen_payments" to setOf("id:1"),
        )

        val plan = legacyMigrationPlan(snapshot, "profile-1", globalKeys)!!

        assertFalse(plan.writes.containsKey("seen_payments@other"))
        assertFalse(plan.removals.contains("seen_payments@other"))
    }

    @Test
    fun `migration flag waits for a successful commit`() {
        assertTrue(notificationMigrationDoneAfterCommit(committed = true))
        assertFalse(notificationMigrationDoneAfterCommit(committed = false))
    }
}
