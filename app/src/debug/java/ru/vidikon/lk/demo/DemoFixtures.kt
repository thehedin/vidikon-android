package ru.vidikon.lk.demo

import okhttp3.Request

/**
 * Вымышленные ответы кабинета, VK, маркета и сайта для debug-demo.
 * Реальных договоров, телефонов и токенов здесь нет.
 */
internal object DemoFixtures {
    data class Payload(
        val body: String,
        val contentType: String,
    )

    fun payload(request: Request): Payload? {
        val host = request.url.host.lowercase()
        val path = request.url.encodedPath
        val route = request.url.queryParameter("r").orEmpty()
        val method = request.method.uppercase()
        return when {
            host == "cabinet.vidikon.tv" -> cabinet(path, route, method)
            host.endsWith("vk.ru") || host.endsWith("vk.com") -> vk(request)
            host == "vidikon.tv" || host.endsWith(".vidikon.tv") -> connect(path, request)
            else -> null
        }
    }

    private fun cabinet(path: String, route: String, method: String): Payload {
        if (route.contains("site/login") && method == "POST") {
            return html(ACCOUNT_INDEX)
        }
        if (route.contains("account/vgroups") || path.contains("account/vgroups")) {
            return Payload(VGROUPS_JSON, "application/json; charset=utf-8")
        }
        if (route.contains("account/index")) {
            return html(ACCOUNT_INDEX)
        }
        if (route.contains("profile/index")) {
            return html(PROFILE)
        }
        if (route.contains("payment/promisedhistory")) {
            return html(PROMISED_HISTORY)
        }
        if (route.contains("payment/history")) {
            return html(PAYMENT_HISTORY)
        }
        if (route.contains("payment/pay")) {
            return html(PAYMENT_FORM)
        }
        if (path == "/" || path.isEmpty() || route.contains("site/login")) {
            return html(LOGIN_PAGE)
        }
        return html(ACCOUNT_INDEX)
    }

    private fun vk(request: Request): Payload {
        val url = request.url.toString()
        val method = request.url.encodedPath.substringAfterLast('/')
        if (method == "market.getAlbums" || url.contains("market.getAlbums")) {
            return Payload(MARKET_ALBUMS, "application/json; charset=utf-8")
        }
        if (method == "market.get" || url.endsWith("/market.get") || url.contains("/market.get?")) {
            return Payload(MARKET_PRODUCTS, "application/json; charset=utf-8")
        }
        if (url.contains("market-39755887")) {
            return html(MARKET_PAGE)
        }
        return html(VK_WALL)
    }

    private fun connect(path: String, request: Request): Payload {
        if (path.contains("admin-ajax.php")) {
            val body = runCatching {
                request.body?.let { requestBody ->
                    val buffer = okio.Buffer()
                    requestBody.writeTo(buffer)
                    buffer.readUtf8()
                }
            }.getOrNull().orEmpty()
            if (body.contains("action=city") || body.contains("action%3Dcity")) {
                return Payload(CONNECT_STREETS, "application/json; charset=utf-8")
            }
            return Payload(CONNECT_SUCCESS, "application/json; charset=utf-8")
        }
        return html(CONNECT_PAGE)
    }

    private fun html(body: String) = Payload(body, "text/html; charset=utf-8")

    const val SUPPORT_HTML = """
        <!DOCTYPE html><html><body style="font-family:sans-serif;padding:16px;">
        <h3>Помощь</h3>
        <p>Демо-режим: форма поддержки не открывает vidikon.tv.</p>
        <p>Телефон для примера: +7 900 000-00-00</p>
        </body></html>
    """

    private const val LOGIN_PAGE = """
        <html><body>
        <form>
          <input type="hidden" name="YII_CSRF_TOKEN" value="demo-csrf">
          <input type="text" name="LoginForm[login]" value="">
        </form>
        </body></html>
    """

    private const val ACCOUNT_INDEX = """
        <html><body>
        <div class="balance-home">1 500,00 руб.</div>
        <a class="show-vgroups" id="agr-000000" url="https://cabinet.vidikon.tv/api.php?r=account/vgroups" crf="demo-csrf">услуги</a>
        </body></html>
    """

    private const val VGROUPS_JSON = """
        {"body":[{"login":"ivanov","tarifdescr":"Интернет-700 700 Мбит/с","rent":"820,00","state":"Активна","address":"г. Рязань, ул. Примерная, д. 1, кв. 1"}]}
    """

    private const val PROFILE = """
        <html><body>
        <div class="panel-form-table"><div class="panel-form-item-label">ФИО</div><div class="panel-form-item-value"><strong>Иванов Иван Иванович</strong></div></div>
        <div class="panel-form-table"><div class="panel-form-item-label">Мобильный телефон</div><div class="panel-form-item-value"><strong>+7 900 000-00-00</strong></div></div>
        <div class="panel-form-table"><div class="panel-form-item-label">Адрес регистрации</div><div class="panel-form-item-value"><strong>г. Рязань, ул. Примерная, д. 1, кв. 1</strong></div></div>
        </body></html>
    """

    private const val PAYMENT_HISTORY = """
        <html><body>
        <table class="panel-grid panel-grid-statistics">
          <thead><tr>
            <th>Дата</th><th>Номер платежа</th><th>Договор</th>
            <th>Состояние</th><th>Способ платежа</th><th>Сумма</th>
          </tr></thead>
          <tbody>
            <tr><td>4 декабря 2026</td><td>900000000101</td><td>000000</td><td>Принят</td><td>Касса</td><td>1 500,00 руб.</td></tr>
            <tr><td>4 ноября 2026</td><td>900000000102</td><td>000000</td><td>Принят</td><td>Касса</td><td>820,00 руб.</td></tr>
            <tr><td>4 октября 2026</td><td>900000000103</td><td>000000</td><td>Принят</td><td>Касса</td><td>820,00 руб.</td></tr>
          </tbody>
        </table>
        </body></html>
    """

    private const val PROMISED_HISTORY = """
        <html><body>
        <table class="panel-grid panel-grid-statistics">
          <thead><tr>
            <th>Запрошен</th><th>Срок действия платежа</th><th>Договор</th>
            <th>Сумма</th><th>Комиссия</th><th>Кто оформил</th><th>Статус</th>
          </tr></thead>
          <tbody>
            <tr><td>20 ноября 2026 10:00</td><td>23 ноября 2026 10:00</td><td>000000</td><td>150,00 руб.</td><td>0,00 руб.</td><td>Оператор Тестовый</td><td>Погашен</td></tr>
            <tr><td>12 октября 2026 09:30</td><td>15 октября 2026 09:30</td><td>000000</td><td>100,00 руб.</td><td>0,00 руб.</td><td>Оператор Тестовый</td><td>Погашен</td></tr>
          </tbody>
        </table>
        </body></html>
    """

    private const val PAYMENT_FORM = """
        <html><body>
        <input type="hidden" name="YII_CSRF_TOKEN" value="demo-csrf">
        <input id="params_2_agrmid" value="000000">
        <input id="params_2_sum" value="820">
        <select id="locationsList"><option selected>000000</option></select>
        <script>minAmount = 10</script>
        </body></html>
    """

    private const val MARKET_PAGE = """
        <html><body>
        <script>{"access_token":"anonym.DemoToken.payload.sig"}</script>
        </body></html>
    """

    private const val MARKET_ALBUMS = """
        {"response":{"items":[{"id":1,"title":"Интернет","count":1,"photo":{"sizes":[]}}]}}
    """

    private const val MARKET_PRODUCTS = """
        {"response":{"items":[{"id":700,"title":"Интернет-700 700 Мбит/с","description":"Домашний интернет 700 Мбит/с","price":{"text":"820 ₽"}}]}}
    """

    private const val VK_WALL = """
        <html><body><script>
        {"apiPrefetchCache":[{"method":"wall.get","response":{"items":[
          {"id":1,"date":1766275200,"text":"Плановые работы на сети 23 декабря с 02:00 до 04:00."},
          {"id":2,"date":1766188800,"text":"В праздничные дни поддержка работает с 9:00 до 21:00."},
          {"id":3,"date":1766102400,"text":"Напоминаем: баланс можно пополнить в кассе без комиссии."}
        ]}}]}
        </script></body></html>
    """

    private const val CONNECT_STREETS = """
        [{"id":"ул Примерная","text":"ул Примерная"}]
    """

    private const val CONNECT_SUCCESS = """
        {"success":true,"data":{"message":"Заявка принята"}}
    """

    private const val CONNECT_PAGE = """
        <!DOCTYPE html><html><body>
        <script>const AddressDB = {"Примерная":["д. 1"]}</script>
        </body></html>
    """
}
