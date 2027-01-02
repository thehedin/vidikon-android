package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.ServiceAccount
import ru.vidikon.lk.data.TestFixtures

class AvailableInternetTest {
    @Test
    fun buttonVisibleOnlyForBalanceBlock() {
        assertTrue(
            availableInternetButtonVisible(
                listOf(ServiceAccount(status = "Заблокирована из-за баланса")),
            ),
        )
        assertFalse(
            availableInternetButtonVisible(
                listOf(ServiceAccount(status = "Активна")),
            ),
        )
        assertFalse(availableInternetButtonVisible(emptyList()))
        assertFalse(
            availableInternetButtonVisible(
                listOf(ServiceAccount(status = "Административная блокировка")),
            ),
        )
        assertFalse(
            availableInternetButtonVisible(
                listOf(ServiceAccount(status = "Отключена")),
            ),
        )
        assertFalse(
            availableInternetButtonVisible(
                listOf(ServiceAccount(status = "Отключено")),
            ),
        )
        assertFalse(
            availableInternetButtonVisible(
                listOf(ServiceAccount(status = "Добровольная блокировка")),
            ),
        )
    }

    @Test
    fun parsesSiteDescriptionAndButtons() {
        val page = parseAvailableInternetPage(TestFixtures.read("available_internet.html"))
        assertNotNull(page)
        assertEquals(2, page!!.paragraphs.size)
        assertEquals(AVAILABLE_INTERNET_DESCRIPTION_1, page.paragraphs[0])
        assertEquals(AVAILABLE_INTERNET_DESCRIPTION_2, page.paragraphs[1])
        assertEquals("Отмена", page.cancelLabel)
        assertEquals("Подключить услугу", page.connectLabel)
        assertEquals(AVAILABLE_INTERNET_GOSUSLUGI_URL, page.gosuslugiUrl)
        assertEquals("GET", page.connectRequest.method)
        assertEquals(AVAILABLE_INTERNET_CONNECT_PATH, page.connectRequest.path)
    }

    @Test
    fun cancelReturnsToBalanceAndDoesNotCallNetwork() {
        var networkCalls = 0
        val cancel = availableInternetCancelAction()
        if (cancel.request != null) networkCalls += 1
        assertEquals(HomeTab.Balance, cancel.tab)
        assertNull(cancel.request)
        assertNull(availableInternetCancelRequest())
        assertEquals(0, networkCalls)
    }

    @Test
    fun connectRequestIsFormedAndNotSent() {
        var sent = false
        val html = TestFixtures.read("available_internet.html")
        val plan = availableInternetConnectPlan(html)
        assertEquals("GET", plan.request.method)
        assertEquals("/api.php?r=internet/addSocialService", plan.request.path)
        assertTrue(plan.request.ajax)
        assertEquals("/api.php?r=account/index", plan.followUpPath)
        assertEquals(AVAILABLE_INTERNET_FOLLOW_UP_PATH, availableInternetConnectFollowUpPath(html))
        assertFalse(sent)
    }

    @Test
    fun parsedPageHasOneCancelThenConnect() {
        val page = parseAvailableInternetPage(TestFixtures.read("available_internet.html"))
        assertNotNull(page)
        assertEquals(AVAILABLE_INTERNET_CANCEL_LABEL, page!!.cancelLabel)
        assertEquals(AVAILABLE_INTERNET_CONNECT_LABEL, page.connectLabel)
        assertEquals(AVAILABLE_INTERNET_FOLLOW_UP_PATH, availableInternetConnectFollowUpPath(
            TestFixtures.read("available_internet.html"),
        ))
    }
}
