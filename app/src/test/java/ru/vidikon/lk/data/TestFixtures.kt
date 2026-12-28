package ru.vidikon.lk.data

import java.nio.charset.StandardCharsets

/** Читает HTML-фикстуры из classpath: app/src/test/resources/fixtures. */
internal object TestFixtures {
    fun read(name: String): String =
        checkNotNull(TestFixtures::class.java.getResourceAsStream("/fixtures/$name")) {
            "Нет фикстуры: $name"
        }.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
}
