package ru.vidikon.lk.data

sealed interface LoginResult {
    data class Success(
        val token: String,
        val balance: BalanceResponse?,
        val accounts: List<ServiceAccount>,
    ) : LoginResult

    data class PasswordChangeRequired(
        val pendingToken: String,
        val form: PasswordChangeForm?,
    ) : LoginResult

    /**
     * [passwordChanged] — пароль на сайте уже изменён, но автоматический
     * вход с новым паролем не удался. Вызывающая сторона сохраняет новый
     * пароль и возвращает пользователя на экран входа.
     */
    data class Failure(
        val message: String,
        val passwordChanged: Boolean = false,
    ) : LoginResult
}

data class Dashboard(
    val balance: BalanceResponse,
    val accounts: List<ServiceAccount>,
)

data class ProfileInfo(
    val fio: String?,
    val phone: String?,
    val address: String?,
    val addressDetail: String? = null,
)

/** Репозиторий приложения: работает напрямую с кабинетом, без серверного адаптера. */
class VidikonRepository(
    private val client: CabinetClient = CabinetClient(),
    private val vkClient: VkClient = VkClient(),
    private val market: MarketClient = MarketClient(),
) {
    suspend fun login(login: String, password: String): LoginResult = client.login(login, password)

    suspend fun changePassword(
        pendingToken: String,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
    ): LoginResult = client.changePassword(pendingToken, currentPassword, newPassword, confirmPassword)

    suspend fun passwordChangeForm(): PasswordChangeForm = client.passwordChangeForm()

    suspend fun continueWithCurrentPassword(): LoginResult = client.continueWithCurrentPassword()

    suspend fun changePasswordInSession(
        form: PasswordChangeForm,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        login: String,
    ): PasswordChangeResult =
        client.changePasswordInSession(form, currentPassword, newPassword, confirmPassword, login)

    suspend fun dashboard(): Dashboard = client.dashboard()

    suspend fun payments(from: String? = null, to: String? = null): PaymentsResponse =
        client.payments(from, to)

    suspend fun invoiceMonthTotals(): InvoiceMonthTotals = client.invoiceMonthTotals()

    suspend fun invoiceCharges(
        period: SpendingMonth? = null,
        agrmid: String? = null,
        vgid: String? = null,
    ): InvoiceChargesPage = client.invoiceCharges(period, agrmid, vgid)

    suspend fun availableInternetPage(): ru.vidikon.lk.AvailableInternetPage =
        client.availableInternetPage()

    suspend fun connectAvailableInternet(): Dashboard = client.connectAvailableInternet()

    /** Только история платежей — для частых проверок зачисления. */
    suspend fun paymentHistory(): List<Payment> = client.paymentHistory()

    suspend fun paymentForm(): PaymentFormInfo = client.paymentForm()

    suspend fun promisedPayment(): PromisedPaymentInfo = client.promisedPayment()

    suspend fun submitPayment(sum: String, email: String): String =
        client.submitPayment(sum, email)

    suspend fun submitPromisedPayment(info: PromisedPaymentInfo, sum: String) =
        client.submitPromisedPayment(info, sum)

    suspend fun voluntaryBlockForm(): VoluntaryBlockForm = client.voluntaryBlockForm()

    suspend fun tariffChangeAccounts(): List<TariffChangeAccount> = client.tariffChangeAccounts()

    suspend fun tariffOptions(vgid: String): List<TariffOption> = client.tariffOptions(vgid)

    suspend fun tariffChangeInfo(vgid: String, tarid: String): TariffChangeInfo =
        client.tariffChangeInfo(vgid, tarid)

    suspend fun submitTariffChange(vgid: String, tarid: String, date: String): String =
        client.submitTariffChange(vgid, tarid, date)

    suspend fun submitVoluntaryBlock(
        form: VoluntaryBlockForm,
        startDate: String,
        endDate: String,
        duration: Int,
    ): VoluntaryBlockResult = client.submitVoluntaryBlock(form, startDate, endDate, duration)

    suspend fun confirmVoluntaryBlock(preview: VoluntaryBlockPreview): VoluntaryBlockResult =
        client.confirmVoluntaryBlock(preview)

    suspend fun profile(): ProfileInfo = client.profile()

    suspend fun vkPosts(limit: Int = VK_WALL_POSTS): List<VkPost> = vkClient.latestPosts(limit)

    /** Каталог тарифов из VK-маркета сообщества: подборки и их товары. */
    suspend fun marketAlbums(): List<MarketAlbum> = market.albums()

    suspend fun marketProducts(albumId: String): List<MarketProduct> = market.products(albumId)

    fun logout() = client.clearSession()
}
