package ru.vidikon.lk.data

import okhttp3.ResponseBody
import okio.Buffer
import java.io.IOException

/**
 * Читает тело ответа с жёстким лимитом. Content-Length может отсутствовать
 * (chunked), поэтому ограничиваем сам поток, а не только заголовок.
 */
internal fun ResponseBody.readTextLimited(
    maxBytes: Long,
    tooLargeMessage: String,
): String {
    val buffer = Buffer()
    var total = 0L
    source().use { source ->
        while (true) {
            val read = source.read(buffer, 8192L)
            if (read == -1L) break
            total += read
            if (total > maxBytes) {
                throw IOException(tooLargeMessage)
            }
        }
    }
    return buffer.readString(contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
}
