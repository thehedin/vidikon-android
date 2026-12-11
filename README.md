<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="Видикон">
</p>

<h1 align="center">Видикон — личный кабинет для Android</h1>

<p align="center">
  <a href="https://github.com/thehedin/vidikon-android/actions/workflows/android.yml"><img alt="Android CI" src="https://github.com/thehedin/vidikon-android/actions/workflows/android.yml/badge.svg"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white">
</p>

Нативная версия личного кабинета интернет-провайдера «Видикон» для Android:
Kotlin, Jetpack Compose, Material 3. Те же экраны, тексты и бизнес-правила,
что в iOS-версии.

> Неофициальный клиент. Проект не связан с провайдером; права на товарные
> знаки принадлежат правообладателю.

## Возможности

- **Баланс** — текущий баланс, обещанный платёж, подсказки.
- **Платежи** — оплата и история платежей с фильтром по периоду.
- **Тарифы и услуги** — текущий тариф, смена тарифного плана, подбор тарифа,
  добровольная блокировка.
- **Новости** — лента новостей провайдера.
- **Помощь** — форма обращения в поддержку.
- **Несколько абонентов** — переключение между сохранёнными профилями.
- **Защита входа** — PIN-код и отпечаток пальца, пароли в зашифрованном
  хранилище (EncryptedSharedPreferences).

## Установка

Готовый подписанный APK всегда лежит в свежем релизе:

**https://github.com/thehedin/vidikon-android/releases/tag/latest**

1. Скачайте `Vidikon-X.Y.Z.apk` из раздела Assets.
2. Разрешите установку из неизвестных источников.
3. Откройте файл и подтвердите установку.

Требуется Android 7.0 (API 24) или новее.

## Сборка

Нужны JDK 17 и Android SDK с платформой 37.

```sh
./gradlew testReleaseUnitTest :app:assembleRelease
```

Готовый APK: `app/build/outputs/apk/release/app-release.apk`.

Для подписи локально создайте `keystore.properties` в корне (файл в
`.gitignore`):

```properties
storeFile=/путь/к/vidikon-release.jks
storePassword=…
keyAlias=vidikon
keyPassword=…
```

В CI те же значения передаются переменными окружения `VIDIKON_KEYSTORE`,
`VIDIKON_STORE_PASSWORD`, `VIDIKON_KEY_ALIAS`, `VIDIKON_KEY_PASSWORD`
(ключ — из секрета `VIDIKON_KEYSTORE_BASE64`).

## CI

GitHub Actions, [`.github/workflows/android.yml`](.github/workflows/android.yml):
на каждый пуш в `main` — unit-тесты, подписанный release-APK, проверка
подписи и публикация в релиз `latest` с контрольной суммой SHA-256.

## Структура

```
app/src/main/java/ru/vidikon/lk/
  MainActivity.kt        экраны и UI на Compose
  VidikonViewModel.kt    состояние кабинета
  data/                  сеть, парсинг HTML, профили, хранилище
app/src/test/            unit-тесты и HTML-фикстуры
```

## Зависимости

OkHttp, Gson, Jsoup, AndroidX Compose / Lifecycle / Work / Security.
