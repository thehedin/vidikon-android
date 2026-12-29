<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="Видикон">
</p>

<h1 align="center">Видикон — личный кабинет для Android</h1>

<p align="center">
  <a href="https://github.com/thehedin/vidikon-android/actions/workflows/android.yml"><img alt="Android CI" src="https://github.com/thehedin/vidikon-android/actions/workflows/android.yml/badge.svg"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white">
</p>

Мобильный личный кабинет абонента интернет-провайдера «Видикон».
Нативное приложение на Kotlin и Jetpack Compose: баланс и платежи всегда
под рукой, управление тарифом и услугами, своевременные уведомления
о важных событиях.

## Возможности

**Личный кабинет**

- **Баланс** — текущий баланс, обещанный платёж, подсказки.
- **Платежи** — пополнение счёта и история платежей с фильтром по периоду.
- **Тарифы и услуги** — текущий тариф, смена тарифного плана, актуальный
  каталог тарифов, добровольная блокировка.

**Подключение**

- **Стать клиентом** — заявка на подключение прямо из приложения.
- **Проверка адреса** — возможность подключения по выбранной улице и дому.

**Новости и уведомления**

- Лента новостей провайдера.
- Уведомления о новостях, новых платежах и необходимости пополнить счёт.
- Периодическая фоновая проверка без участия пользователя; каждую категорию
  уведомлений можно отключить в настройках.

**Несколько абонентов**

- Переключение между сохранёнными профилями.

**Безопасность**

- Вход по номеру договора и паролю; защита экрана PIN-кодом и отпечатком
  пальца.
- Пароли хранятся в зашифрованном хранилище (EncryptedSharedPreferences).
- Полное удаление данных при выходе из аккаунта.

**Оформление**

- Фирменная палитра, плавные переходы между экранами, экран приветствия
  при первом запуске и приветствие по имени после входа.

## Установка

Готовый подписанный APK всегда лежит в свежем релизе:

**https://github.com/thehedin/vidikon-android/releases/latest**

1. Скачайте `Vidikon-X.Y.Z.apk` из раздела Assets.
2. Разрешите установку из неизвестных источников.
3. Откройте файл и подтвердите установку.

Требуется Android 7.0 (API 24) или новее.

## Скриншоты

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/android/01-welcome.jpg" width="250" alt="Добро пожаловать"><br>Добро пожаловать</td>
    <td align="center"><img src="docs/screenshots/android/02-address-check.jpg" width="250" alt="Проверка адреса"><br>Проверка адреса</td>
    <td align="center"><img src="docs/screenshots/android/03-tariffs.jpg" width="250" alt="Тарифы Видикон"><br>Тарифы Видикон</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/android/04-login.jpg" width="250" alt="Вход"><br>Вход</td>
    <td align="center"><img src="docs/screenshots/android/05-greeting.jpg" width="250" alt="Приветствие после входа"><br>Приветствие после входа</td>
    <td align="center"><img src="docs/screenshots/android/06-balance.jpg" width="250" alt="Баланс"><br>Баланс</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/android/07-payments.jpg" width="250" alt="Платежи"><br>Платежи</td>
    <td align="center"><img src="docs/screenshots/android/08-payment-history.jpg" width="250" alt="История платежей"><br>История платежей</td>
    <td align="center"><img src="docs/screenshots/android/09-services.jpg" width="250" alt="Тарифы и услуги"><br>Тарифы и услуги</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/android/10-news.jpg" width="250" alt="Новости"><br>Новости</td>
    <td align="center"><img src="docs/screenshots/android/11-help.jpg" width="250" alt="Помощь"><br>Помощь</td>
    <td align="center"><img src="docs/screenshots/android/12-security.jpg" width="250" alt="Безопасность"><br>Безопасность</td>
  </tr>
</table>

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
подписи и публикация в релиз версии (`vX.Y.Z`) с контрольной суммой SHA-256.

## Структура

```
app/src/main/java/ru/vidikon/lk/
  MainActivity.kt        экраны и UI на Compose
  VidikonViewModel.kt    состояние кабинета
  data/                  сеть, парсинг HTML, профили, хранилище
  ui/                    стартовые экраны, тема
app/src/test/            unit-тесты и HTML-фикстуры
```

## Зависимости

OkHttp, Gson, Jsoup, AndroidX Compose / Lifecycle / Work / Security.

