package ru.vidikon.lk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Небольшой кэш картинок новостей — без дополнительных зависимостей в APK. */
private object RemoteImageCache {
    private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024L

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        // Ссылки ВК могут редиректить куда угодно: разрешаем только исходный
        // https-адрес, редиректы не выполняем (3xx вернёт !isSuccessful).
        .followRedirects(false)
        .build()

    private val cache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(url: String): Bitmap? = withContext(Dispatchers.IO) {
        // Картинки приходят из внешнего JSON ВК: разрешаем только https.
        if (!url.startsWith("https://", ignoreCase = true)) return@withContext null
        cache.get(url)?.let { return@withContext it }
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val body = response.body ?: return@withContext null
            // Не тянем в память заведомо огромный файл: картинка новости
            // не должна ронять приложение из-за OutOfMemory. Content-Length
            // может отсутствовать (chunked), поэтому ограничиваем сам поток.
            if (body.contentLength() > MAX_IMAGE_BYTES) return@withContext null
            val output = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0L
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) return@withContext null
                    output.write(chunk, 0, read)
                }
            }
            val bytes = output.toByteArray()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sample = maxOf(1, bounds.outWidth / 1080, bounds.outHeight / 720)
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: return@withContext null
            cache.put(url, bitmap)
            bitmap
        }
    }
}

@Composable
fun RemoteImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, url) {
        // Слот LazyColumn переиспользуется под другую новость: прежняя
        // картинка не должна показываться, пока грузится новая.
        value = null
        value = attemptOrNull { RemoteImageCache.load(url) }
    }
    bitmap?.let { loaded ->
        Image(
            bitmap = loaded.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Fit,
        )
    }
}
