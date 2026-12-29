package ru.vidikon.lk.data

import java.math.BigDecimal

data class PasswordChangeForm(
    val action: String,
    val csrf: String,
    val fields: List<String> = emptyList(),
    val requirements: String? = null,
    val r: String = "password/settings",
    val submitName: String = "yt0",
    val submitValue: String = "Сменить",
)

sealed interface PasswordChangeResult {
    /**
     * Пароль изменён, а сессия уже пересоздана повторным входом с новым
     * паролем: кабинет разрывает прежнюю сессию сразу после смены.
     */
    data class Changed(val session: LoginResult.Success) : PasswordChangeResult

    /**
     * [form] — обновлённая форма из ответа кабинета при ошибке валидации.
     * Нужна, чтобы повторная отправка использовала актуальный CSRF.
     * [passwordChanged] — пароль на сайте уже изменён, но автоматический
     * вход с ним не удался: вызывающая сторона должна сохранить новый
     * пароль и показать экран входа, а не оставлять мёртвую сессию.
     */
    data class Failure(
        val message: String,
        val form: PasswordChangeForm? = null,
        val passwordChanged: Boolean = false,
    ) : PasswordChangeResult
}

data class BalanceResponse(
    val balance: String? = null,
    val currency: String? = null,
)

data class Payment(
    val date: String? = null,
    val amount: String? = null,
    val status: String? = null,
    val method: String? = null,
    val paymentId: String? = null,
    val contract: String? = null,
    val validUntil: String? = null,
    val fee: String? = null,
    val operator: String? = null,
)

data class PaymentsResponse(
    val items: List<Payment> = emptyList(),
    val promised: List<Payment> = emptyList(),
)

/** Данные нативной формы оплаты, полученные со страницы кабинета. */
data class PaymentFormInfo(
    val agreement: String? = null,
    val agrmid: String? = null,
    val csrf: String? = null,
    val sum: String? = null,
    /** Точная десятичная сумма из кабинета: Double терял копейки. */
    val minAmount: BigDecimal? = null,
)

/** Данные нативной формы обещанного платежа. */
data class PromisedPaymentInfo(
    val agreement: String? = null,
    val agrmid: String? = null,
    val csrf: String? = null,
    val validUntil: String? = null,
    val minAmount: String? = null,
    val maxAmount: String? = null,
    val recommendedAmount: String? = null,
    /** Точная десятичная плата из кабинета: Double терял копейки. */
    val fee: BigDecimal? = null,
)

data class ServiceAccount(
    val login: String? = null,
    val tariff: String? = null,
    val rent: String? = null,
    val status: String? = null,
    val address: String? = null,
)

/** Учётная запись из step=1 смены тарифа. */
data class TariffChangeAccount(
    val vgid: String,
    val account: String,
    val currentTariff: String,
    val fee: String,
)

/** Тариф, доступный для смены, из step=2. */
data class TariffOption(
    val tarid: String,
    val name: String,
    val description: String,
    val fee: String,
)

/** Данные step=3: форма подтверждения смены тарифа. */
data class TariffChangeInfo(
    val vgid: String,
    val tarid: String,
    val account: String,
    val tariff: String,
    val defaultDate: String,
)

/** Данные нативной формы добровольной блокировки, полученные со страницы кабинета. */
data class VoluntaryBlockForm(
    val agreement: String? = null,
    val agrmid: String? = null,
    val account: String? = null,
    val vgid: String? = null,
    val available: String? = null,
    val period: String? = null,
    val note: String? = null,
    val csrf: String? = null,
    val startDate: String? = null,
    val scheduled: List<ScheduledBlock> = emptyList(),
)

data class ScheduledBlock(
    val account: String? = null,
    val from: String? = null,
    val to: String? = null,
    val state: String? = null,
)

data class VoluntaryBlockPreview(
    val agreement: String? = null,
    val account: String? = null,
    val from: String? = null,
    val to: String? = null,
    val csrf: String? = null,
    val agrmid: String? = null,
    val vgid: String? = null,
    val duration: String? = null,
    val done: String? = null,
)

sealed interface VoluntaryBlockResult {
    data class NeedConfirm(val preview: VoluntaryBlockPreview) : VoluntaryBlockResult
    data class Success(val message: String) : VoluntaryBlockResult
    data class Failure(val message: String) : VoluntaryBlockResult
}

