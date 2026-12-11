package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Проверка парсеров нативной формы добровольной блокировки. */
class VoluntaryBlockParserTest {
    @Test
    fun parsesVoluntaryBlockForm() {
        val form = parseVoluntaryBlockForm(TestFixtures.read("voluntary_block_step1.html"))
        assertNotNull(form)
        assertEquals("000001", form!!.agreement)
        assertEquals("90003", form.agrmid)
        assertEquals("demo-account-1", form.account)
        assertEquals("92001", form.vgid)
        assertEquals("2", form.available)
        assertTrue(form.period.orEmpty().contains("7"))
        assertEquals("25.11.2026", form.startDate)
        assertNotNull(form.csrf)
        assertTrue(form.scheduled.isEmpty())
    }

    @Test
    fun parsesVoluntaryBlockPreview() {
        val preview = parseVoluntaryBlockPreview(TestFixtures.read("voluntary_post_invalid_date.html"))
        assertNotNull(preview)
        assertEquals("000001", preview!!.agreement)
        assertEquals("demo-account-1", preview.account)
        assertEquals("01.01.2020", preview.from)
        assertEquals("08.01.2020", preview.to)
        assertEquals("7", preview.duration)
        assertEquals("2", preview.done)
        assertEquals("92001", preview.vgid)
        assertEquals("90003", preview.agrmid)
        assertNotNull(preview.csrf)
    }

    @Test
    fun findsVoluntaryBlockSuccessMessage() {
        val plain = "<html><body><div class=\"alert alert-success\">Блокировка создана</div></body></html>"
        assertEquals("Блокировка создана", voluntaryBlockSuccessMessage(plain))

        val withPeriod =
            "<html><body><p>Блокировка с 25.11.2026 по 02.12.2026 назначена</p></body></html>"
        assertEquals(
            "Блокировка с 25.11.2026 по 02.12.2026 назначена",
            voluntaryBlockSuccessMessage(withPeriod),
        )

        val reverse = "<html><body><p>Успешно запланирована блокировка</p></body></html>"
        assertEquals("Успешно запланирована блокировка", voluntaryBlockSuccessMessage(reverse))

        val invalid = TestFixtures.read("voluntary_post_invalid_date.html")
        assertEquals(null, voluntaryBlockSuccessMessage(invalid))
    }

    @Test
    fun doesNotTreatRejectionAsSuccess() {
        assertEquals(
            null,
            voluntaryBlockSuccessMessage("<html><body><p>Блокировка не создана</p></body></html>"),
        )
        assertEquals(
            null,
            voluntaryBlockSuccessMessage(
                "<html><body><p>Не удалось назначить блокировку</p></body></html>",
            ),
        )
        assertEquals(
            null,
            voluntaryBlockSuccessMessage(
                "<html><body><p>Блокировка не может быть создана</p></body></html>",
            ),
        )
        assertEquals(
            null,
            voluntaryBlockSuccessMessage(
                "<html><body><p>Не создана блокировка</p></body></html>",
            ),
        )
    }

    @Test
    fun doesNotTreatFutureOrInstructionAsSuccess() {
        assertEquals(
            null,
            voluntaryBlockSuccessMessage(
                "<html><body><p>Блокировка будет создана после подтверждения</p></body></html>",
            ),
        )
        assertEquals(
            null,
            voluntaryBlockSuccessMessage(
                "<html><body><p>Блокировка может быть назначена на выбранный период</p></body></html>",
            ),
        )
        assertEquals(
            null,
            voluntaryBlockSuccessMessage(
                "<html><body><p>Планируется назначена блокировка</p></body></html>",
            ),
        )
    }

    @Test
    fun ignoresInstructionInPreviousSentence() {
        val html = "<html><body><p>Блокировку можно назначить позже!" +
            " Блокировка создана</p></body></html>"
        assertEquals("Блокировка создана", voluntaryBlockSuccessMessage(html))
    }
}
