package ru.vidikon.lk.data

import android.content.Context
import java.io.File

/**
 * Удаляет с диска все файлы хранилища SharedPreferences с именем [fileName].
 *
 * Кроме основного `name.xml` Android оставляет резервную копию `name.xml.bak`:
 * перед записью текущий файл переименовывается в `.bak`, а при сбое записи
 * (нет места, ошибка диска) резервная копия не удаляется. При следующем запуске
 * она молча восстанавливается вместо основного файла — вместе с keyset, который
 * EncryptedSharedPreferences держит в том же файле. Поэтому недостаточно удалить
 * только `name.xml`: стираются все файлы вида `name.xml*`.
 *
 * Возвращает true, только если после удаления в каталоге не осталось ни одного
 * файла этого хранилища.
 */
internal fun deletePreferenceFiles(appContext: Context, fileName: String): Boolean =
    deletePreferenceFiles(File(appContext.dataDir, "shared_prefs"), fileName)

/**
 * Стирает файл хранилища через Context и добивает `.bak`/keyset.
 * Одного `edit().clear()` мало: живой EncryptedSharedPreferences может
 * вернуть старые значения из памяти.
 */
internal fun deleteSharedPreferenceStore(appContext: Context, fileName: String): Boolean =
    deleteSharedPreferenceStore(
        deleteNamedStore = { appContext.deleteSharedPreferences(fileName) },
        deleteLeftoverFiles = { deletePreferenceFiles(appContext, fileName) },
    )

/**
 * [Context.deleteSharedPreferences] может бросить исключение. Добивка `.bak`
 * всё равно нужна: иначе при следующем запуске Android восстановит файл.
 */
internal fun deleteSharedPreferenceStore(
    deleteNamedStore: () -> Unit,
    deleteLeftoverFiles: () -> Boolean,
): Boolean {
    runCatching(deleteNamedStore)
    return deleteLeftoverFiles()
}

/**
 * После попытки удаления живой экземпляр и поколение сбрасываются всегда:
 * даже при частичном сбое EncryptedSharedPreferences не должен отдать
 * старый PIN или профили из памяти.
 */
internal fun resetLiveStoreAfterDelete(
    deleteSucceeded: Boolean,
    invalidateCache: () -> Unit,
    bumpGeneration: () -> Unit,
    resetMemory: () -> Unit,
): Boolean {
    invalidateCache()
    bumpGeneration()
    resetMemory()
    return deleteSucceeded
}

/**
 * Профили (в отличие от PIN и ключей) при частичном сбое удаления не затираем
 * из памяти: вызывающий код получит false и сохранит последний известный снимок
 * для повтора или восстановления.
 */
internal fun resetProfileStoreAfterDelete(
    deleteSucceeded: Boolean,
    invalidateCache: () -> Unit,
    bumpGeneration: () -> Unit,
    resetMemory: () -> Unit,
): Boolean {
    if (deleteSucceeded) {
        invalidateCache()
        bumpGeneration()
        resetMemory()
    }
    return deleteSucceeded
}

internal fun deletePreferenceFiles(directory: File, fileName: String): Boolean {
    fun leftovers(): List<File> = directory
        .listFiles { file -> isPreferenceFile(file.name, fileName) }
        ?.toList()
        .orEmpty()
    leftovers().forEach { file ->
        // Файл мог исчезнуть между листингом и удалением — это не ошибка.
        if (!file.delete() && file.exists()) return false
    }
    return leftovers().isEmpty()
}

/** Основной файл, его резервные копии и отдельный файл keyset старых версий библиотеки. */
internal fun isPreferenceFile(name: String, fileName: String): Boolean =
    name.startsWith("$fileName.xml") || name == "${fileName}_preferences_keyset.xml"
