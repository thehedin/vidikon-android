package ru.vidikon.lk

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Каналы и показатель локальных уведомлений приложения. */
object AppNotifications {
    const val CHANNEL_NEWS = "vidikon_news"
    const val CHANNEL_BILLING = "vidikon_billing"

    const val EXTRA_OPEN_TAB = "open_tab"
    const val EXTRA_PROFILE_ID = "profile_id"
    const val EXTRA_OPEN_TOP_UP = "open_top_up"
    const val EXTRA_TOP_UP_AMOUNT = "top_up_amount"
    const val TAB_NEWS = "news"
    const val TAB_PAYMENTS = "payments"
    const val TAB_BALANCE = "balance"

    private const val ID_NEWS = 1001

    /** Отдельные диапазоны, чтобы уведомления разных типов не перекрывались. */
    private const val ID_PAYMENT_BASE = 1_000_000
    private const val ID_BALANCE_BASE = 2_000_000
    private const val ID_BLOCK_NOTICE_BASE = 3_000_000

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NEWS,
                "Новости Видикон",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Новые записи сообщества ВКонтакте" },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BILLING,
                "Баланс и платежи",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Изменения баланса и новые платежи" },
        )
    }

    fun showNews(context: Context, text: String): Boolean {
        val parts = newsNotificationParts(text)
        val title = parts.first
        val body = parts.second
        return show(
            context = context,
            id = ID_NEWS,
            channel = CHANNEL_NEWS,
            title = title,
            text = body,
            publicText = "Новости сообщества «Видикон»",
            tab = TAB_NEWS,
            profileId = null,
        )
    }

    fun showInsufficientFunds(
        context: Context,
        profileId: String,
        contract: String?,
        address: String?,
        shortfall: Double,
    ): Boolean {
        val body = listOfNotNull(
            "Пополните баланс: не хватает ${formatRubles(shortfall)}",
            profileLine(contract, address),
        ).joinToString("\n")
        return show(
            context = context,
            id = profileNotificationId(profileId, ID_BALANCE_BASE),
            channel = CHANNEL_BILLING,
            title = "Денег недостаточно",
            text = body,
            publicText = "Проверьте баланс лицевого счёта",
            tab = TAB_BALANCE,
            profileId = profileId,
        )
    }

    /**
     * 1-е число: услуги уже заблокированы по балансу.
     * Тап открывает форму пополнения с той же суммой, что на главной.
     */
    fun showBalanceBlockNotice(
        context: Context,
        profileId: String,
        amount: Double,
    ): Boolean {
        val text = balanceBlockNoticeText(amount)
        return show(
            context = context,
            id = profileNotificationId(profileId, ID_BLOCK_NOTICE_BASE),
            channel = CHANNEL_BILLING,
            title = "Видикон",
            text = text,
            publicText = "Проверьте баланс лицевого счёта",
            tab = TAB_BALANCE,
            profileId = profileId,
            openTopUp = true,
            topUpAmount = balanceBlockTopUpInput(amount),
        )
    }

    fun showPayment(
        context: Context,
        profileId: String,
        contract: String?,
        address: String?,
        text: String,
    ): Boolean {
        val body = listOfNotNull(text, profileLine(contract, address)).joinToString("\n")
        return show(
            context = context,
            id = profileNotificationId(profileId, ID_PAYMENT_BASE),
            channel = CHANNEL_BILLING,
            title = "Новый платёж",
            text = body,
            publicText = "Поступил новый платёж",
            tab = TAB_PAYMENTS,
            profileId = profileId,
        )
    }

    /**
     * Подтверждение зачисления оплаты, отправленной из приложения:
     * это ответ на действие самого пользователя, поэтому не зависит
     * от переключателя «Новые платежи».
     */
    fun showPaymentCredited(
        context: Context,
        profileId: String,
        contract: String?,
        address: String?,
        amount: Double?,
    ): Boolean {
        val body = listOfNotNull(
            // Сумму может не быть в тексте истории: не показываем «0 рублей».
            amount?.let { "Платёж на сумму ${formatRubles(it)} зачислен на баланс" }
                ?: "Платёж зачислен на баланс",
            profileLine(contract, address),
        ).joinToString("\n")
        return show(
            context = context,
            id = profileNotificationId(profileId, ID_PAYMENT_BASE),
            channel = CHANNEL_BILLING,
            title = "Платёж зачислен",
            text = body,
            publicText = "Платёж зачислен на баланс",
            tab = TAB_PAYMENTS,
            profileId = profileId,
        )
    }

    fun tabFromExtra(value: String?): HomeTab = when (value) {
        TAB_NEWS -> HomeTab.Notifications
        TAB_PAYMENTS -> HomeTab.Payments
        TAB_BALANCE -> HomeTab.Balance
        else -> HomeTab.Balance
    }

    /** Убирает из шторки уведомления удалённого абонента. */
    fun cancelProfile(context: Context, profileId: String) {
        // Тот же lock, что у показа: отмена не должна разойтись с notify.
        synchronized(notificationStateLock) {
            val manager = NotificationManagerCompat.from(context)
            manager.cancel(profileNotificationId(profileId, ID_PAYMENT_BASE))
            manager.cancel(profileNotificationId(profileId, ID_BALANCE_BASE))
            manager.cancel(profileNotificationId(profileId, ID_BLOCK_NOTICE_BASE))
        }
    }

    /** Полный выход или стирание: в шторке не должно остаться данных абонентов. */
    fun cancelAll(context: Context) {
        // Тот же lock, что у показа: cancelAll не должен разойтись с notify.
        synchronized(notificationStateLock) {
            NotificationManagerCompat.from(context).cancelAll()
        }
    }

    /** Договор и адрес подключения — в каждом уведомлении по абоненту. */
    private fun profileLine(contract: String?, address: String?): String? {
        val cleanContract = contract?.trim()?.takeIf { it.isNotEmpty() }
        val cleanAddress = address?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanContract == null && cleanAddress == null) return null
        return listOfNotNull(
            cleanContract?.let { "Договор $it" },
            cleanAddress,
        ).joinToString(" • ")
    }

    private fun profileNotificationId(profileId: String, base: Int): Int =
        base + stableProfileSlot(profileId)

    /** Проверяем и разрешение на уведомления, и конкретный канал. */
    private fun canShow(context: Context, channel: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return false
            // Канал могли удалить в системных настройках. notify() в этом случае
            // молча ничего не покажет, поэтому нельзя считать уведомление доставленным.
            val created = manager.getNotificationChannel(channel) ?: return false
            if (created.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    // Разрешение и канал проверяются в canShow; notify дополнительно обёрнут
    // в runCatching на случай, если система отзовёт разрешение между проверками.
    @SuppressLint("MissingPermission")
    private fun show(
        context: Context,
        id: Int,
        channel: String,
        title: String,
        text: String,
        publicText: String,
        tab: String,
        profileId: String?,
        openTopUp: Boolean = false,
        topUpAmount: String? = null,
    ): Boolean = synchronized(notificationStateLock) {
        showLocked(
            context, id, channel, title, text, publicText, tab, profileId, openTopUp, topUpAmount,
        )
    }

    /**
     * Вызывается под [notificationStateLock]: проверка маркера wipe, показ и
     * его снятие не должны перемешиваться с очисткой при полном выходе
     * (иначе notify мог проскочить между cancelAll и снятием маркера).
     */
    @SuppressLint("MissingPermission")
    private fun showLocked(
        context: Context,
        id: Int,
        channel: String,
        title: String,
        text: String,
        publicText: String,
        tab: String,
        profileId: String?,
        openTopUp: Boolean = false,
        topUpAmount: String? = null,
    ): Boolean {
        // Пока идёт полный выход, фоновый worker не должен показывать или
        // воскрешать уведомления об абоненте, которого уже удаляют.
        if (WipeState.isPending(context)) return false
        if (!canShow(context, channel)) return false
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, tab)
            if (profileId != null) putExtra(EXTRA_PROFILE_ID, profileId)
            if (openTopUp) {
                putExtra(EXTRA_OPEN_TOP_UP, true)
                if (!topUpAmount.isNullOrBlank()) putExtra(EXTRA_TOP_UP_AMOUNT, topUpAmount)
            }
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(context, id, intent, flags)

        // На экране блокировки показываем обезличенную версию: суммы, договор
        // и адрес видны только после разблокировки телефона.
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Видикон")
            .setContentText(publicText)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        val shown = runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }.isSuccess
        // Полный выход мог начаться в момент показа: его cancelAll уже
        // прошёл, и это уведомление осталось бы в шторке единственным —
        // с договором и адресом удалённого абонента. Снимаем его сами.
        if (shown && WipeState.isPending(context)) {
            NotificationManagerCompat.from(context).cancel(id)
            return false
        }
        return shown
    }
}

/** Заголовок и тело новости без повтора одной и той же строки. */
internal fun newsNotificationParts(text: String): Pair<String, String> {
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
    val heading = lines.firstOrNull()?.takeIf { it.length <= 60 }
    val title = heading ?: "Новость от Видикон"
    val body = when {
        heading != null && lines.size > 1 -> lines.drop(1).joinToString("\n")
        heading != null -> ""
        else -> text
    }
    return title to body
}

internal fun stableProfileSlot(profileId: String, range: Int = 1_000_000): Int {
    var hash = 0x811c9dc5.toInt()
    profileId.forEach { ch ->
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    return (hash and 0x7fffffff) % range
}
