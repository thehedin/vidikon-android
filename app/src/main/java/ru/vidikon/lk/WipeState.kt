package ru.vidikon.lk

import android.annotation.SuppressLint
import android.content.Context

/**
 * Маркер незавершённого полного выхода. Хранится в обычных SharedPreferences,
 * а не в зашифрованных профилях: он должен пережить сбой чтения Keystore и
 * уничтожение процесса посреди очистки. Пока флаг установлен, фоновый worker
 * не показывает уведомления и не пишет состояние, а следующий холодный старт
 * завершает удаление данных.
 *
 * Здесь намеренно используется commit(), а не apply(): флаг должен быть на
 * диске до начала удаления, иначе при падении процесса выход потеряется.
 */
@SuppressLint("ApplySharedPref", "UseKtx")
internal object WipeState {
    private const val PREFS = "vidikon_wipe"
    private const val KEY = "wipe_pending"

    fun isPending(context: Context): Boolean =
        prefs(context).getBoolean(KEY, false)

    /** true — маркер действительно записан на диск. */
    fun markPending(context: Context): Boolean =
        prefs(context).edit().putBoolean(KEY, true).commit()

    /** true — маркер действительно снят с диска. */
    fun clear(context: Context): Boolean =
        prefs(context).edit().remove(KEY).commit()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
