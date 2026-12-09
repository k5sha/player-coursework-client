# 🎵 Music Player

![Java](https://img.shields.io/badge/Java-25-f89820?logo=openjdk&logoColor=white)
![JavaFX](https://img.shields.io/badge/JavaFX-25-58a6ff)
![Apache Maven](https://img.shields.io/badge/Maven-3.10.0-C71A36?logo=apachemaven&logoColor=white)
![SQLite](https://img.shields.io/badge/SQLite-3.54.1-003B57?logo=sqlite&logoColor=white)

> 🔗 **Сервер:** [k5sha/player-coursework-server](https://github.com/k5sha/player-coursework-server)

# 💡 Ідея
Ідея проєкту - спрощена модель домашнього стрімінгу. Централізований сервер зберігає музичну
бібліотеку, а клієнт надає до неї доступ будь-де: треки автоматично кешуються локально, тож
плеєр повноцінно працює й без сервера, а при відновленні зв'язку бібліотека синхронізується
у фоновому режимі.

Інтерфейс свідомо імітує консольну естетику: моноширинний шрифт,
панелі з рамками та підписами у квадратних дужках, текстовий прогрес-бар `[████]` і
кліпаючий курсор у статусному рядку

## 📸 Скріншот

![Інтерфейс Music Player](docs/screenshot.png)

## ✨ Основні можливості

### ⚙️ Керування бібліотекою і плейлистами

- пошук та фільтрація треків у реальному часі (назва, виконавець, альбом, файл);
- групове виділення треків для **масового завантаження на сервер** або видалення
  (з сервера чи локально) з підсумками операції;
- перемикання плейлистів **без зупинки поточного відтворення** (перегляд плейлиста окремий від
  активації черги відтворення);
- взаємовиключні режими повтору (`усі` / `один`) і перемішування;
- створення та видалення плейлистів; «Усі треки» - базовий плейлист, до якого потрапляє все.

### 🔄 Синхронізація та офлайн-режим

- автоматична **фонова синхронізація** при запуску та після додавання файлів; ручна - кліком
  на індикатор сервера;
- статуси треків: **`Сервер`** · **`Кеш`** · **`Локально`**;
- локальний кеш у `~/musicplayer-cache/` (файли `track-<id>.<ext>`); відсутні треки автоматично
  підтягуються з сервера перед відтворенням;
- офлайн-режим: індикатор «Сервер: офлайн», повідомлення «Сервер недоступний - працюємо локально»,
  відкладені видалення плейлистів (повторюються при наступній синхронізації);
- дедуплікація треків за шляхом, нормалізованою назвою файлу або парою «виконавець + назва + тривалість».

### ▶️ Відтворення

- формати **MP3, WAV, FLAC, OGG, AIFF, AU** - декодування через Java Sound SPI
  (`mp3spi`, `vorbisspi`, `jflac-codec`) з приведенням до 16-бітного PCM;
- відтворення, пауза, перемотування кліком по прогрес-бару, гучність, автоперехід до наступного треку;
- відновлення позиції, гучності, режимів та налаштувань еквалайзера після перезапуску.

### 📡 Радіо

- п'ять вбудованих пресетів (SomaFM Groove Salad / Drone Zone / DEF CON, FIP, Radio Paradise);
- асинхронний пошук станцій через [radio-browser.info](https://www.radio-browser.info)
  (за назвою або тегом);
- підключення до довільної URL-адреси потоку з індикацією `ПОТІК / LIVE`.

### 🎛 Еквалайзер

- три смуги - **Низькі / Середні / Високі**, діапазон **−12…+12 дБ**, крок 1 дБ;
- пресети: **Плоский**, **Бас**, **Вокал**, **Високі** та кнопка скидання;

## 🏛 Архітектура

Клієнт — один Maven-модуль `player-coursework-client` (окремих модулів
`player-core` / `player-ui` у поточній версії немає). Базовий пакет —
`ua.kpi.musicplayer`.

| Пакет | Призначення |
|---|---|
| `ua.kpi.musicplayer` | `Launcher`, `MusicPlayerApplication` — точка входу та JavaFX-застосунок |
| `audio.engine` | `SimpleAudioPlayer` — відтворення через Java Sound |
| `audio.equalizer` | `Equalizer` — трисмуговий еквалайзер |
| `audio.metadata` | `AudioMetadataReader` — читання метаданих аудіофайлів |
| `audio.queue` | `PlaybackQueue`, `TrackCursor`, `QueueTrackCursor` — черга та обхід треків |
| `config` | `AppConfig` — конфігурація клієнта |
| `model` | `Track`, `Playlist`, `RadioStation`, `PlayerSnapshot`, `MediaInfoFormatter`, `MediaSummaryFormatter` |
| `radio` | `RadioBrowserClient` — пошук радіостанцій |
| `repository` | `TrackStorage`, `PlayerSnapshotStorage` — SQLite та збережений стан |
| `service` | `TrackCatalogService` — операції з каталогом треків |
| `sync` | `LibrarySyncService`, `TrackSyncClient`, `PlaylistSyncClient` та result-класи |
| `util` | `RetryPolicy` — повторні спроби HTTP-запитів |
| `view` | `MainView`, `MainViewContext` — головне вікно |
| `view.component` | `LibraryPane`, `RadioPane`, `EqualizerPane`, `PlayerControlBar`, `ViewSupport` |
| `viewmodel` | `MusicPlayerViewModel`, `PlayerState`, `PlayerStateListener` — стан і реакція UI |

## 🧩 Шаблони проєктування

| Патерн | Реалізація | Застосування |
|---|---|---|
| **Iterator** | `TrackCursor` + `QueueTrackCursor` | послідовний обхід черги з урахуванням повтору та перемішування |
| **Memento** | `PlayerSnapshot` + `PlayerSnapshotStorage` | збереження/відновлення позиції, гучності, режимів та еквалайзера |
| **Observer** | `PlayerState` + `PlayerStateListener` | реакція інтерфейсу на зміни стану відтворення |
| **Strategy / Visitor** | `MediaInfoFormatter` + `MediaSummaryFormatter` | взаємозамінне форматування відомостей про трек і радіостанцію |
| **MVVM** | `MusicPlayerViewModel` + `view.*` | відокремлення стану та логіки від JavaFX-інтерфейсу |

## 🛠 Технології

| Технологія | Роль |
|---|---|
| **Java 25** | мова та платформа (`maven.compiler.release=25`) |
| **JavaFX 25** | графічний інтерфейс (`javafx-controls`) |
| **Java Sound + SPI** | декодування та відтворення: `mp3spi 1.9.5.4`, `vorbisspi 1.0.3.3`, `jflac-codec 1.5.2` |
| **SQLite** | локальна база бібліотеки (`sqlite-jdbc 3.54.1.0`) |
| **`java.net.http`** | REST-клієнт синхронізації, JSON - власний мінімальний парсер, без сторонніх бібліотек |
| **Maven** | збірка, `javafx-maven-plugin 0.0.8` для запуску клієнта |

## 🌐 Взаємодія з сервером

Клієнт працює з медіасервером
**[`player-coursework-server`](https://github.com/k5sha/player-coursework-server)**,
за замовчуванням `http://localhost:8080`:

| Метод | Ендпоінт | Призначення |
|---|---|---|
| `GET` | `/tracks` | список треків на сервері |
| `POST` | `/tracks/upload` | завантаження файлу (multipart/form-data) |
| `GET` | `/tracks/{id}/file` | завантаження файлу у локальний кеш |
| `DELETE` | `/tracks/{id}` | видалення треку з сервера |
| `GET` | `/playlists` | список віддалених плейлистів |
| `POST` | `/playlists` | створення/оновлення плейлиста (JSON) |
| `DELETE` | `/playlists/{id}` | видалення плейлиста |

Синхронізація **двостороння**: локальні треки завантажуються на сервер, віддалені - качаються
в кеш, плейлисти узгоджуються в обидва боки. Якщо сервер недоступний, клієнт продовжує
повноцінно працювати локально.

## 📁 Локальні дані

| Шлях | Призначення |
|---|---|
| `~/musicplayer.db` | SQLite-база: треки, плейлисти, зв'язки, відкладені видалення |
| `~/musicplayer-cache/` | кеш аудіофайлів, завантажених із сервера |
| `~/musicplayer-state.properties` | збережений стан плеєра (Memento) |

## 🚀 Збірка та запуск

**Вимоги:** JDK 25, Apache Maven. Сервер
[`player-coursework-server`](https://github.com/k5sha/player-coursework-server) —
необов'язковий (без нього клієнт працює в локальному режимі).

```bash
# Зібрати клієнт і створити app-image через jpackage
mvn -B -DskipTests package

# Запустити JavaFX-клієнт у режимі розробки
mvn javafx:run
```

Готовий app-image з'являється в `../dist/MusicPlayer` (Windows/Linux) або
`../dist/MusicPlayer.app` (macOS). Перевірка компіляції та тестів:
`mvn test-compile` і `mvn test` з кореня проєкту.

## ⌨️ Гарячі клавіші

| Клавіша | Дія |
|---|---|
| `1`–`3` | перемикання вкладок Бібліотека / Радіо / Еквалайзер |
| `Enter` | відтворити вибраний трек |
| подвійний клік | відтворити трек / підключити радіостанцію |

## 📂 Структура проєкту

```text
player-coursework-client/
├── .github/
│   └── workflows/
│       └── release.yml                  # CI: релізи для Windows/macOS/Linux
├── .gitattributes                       # LF/CRLF для скриптів
├── .gitignore
├── docs/
│   └── screenshot.png                   # скріншот інтерфейсу
├── packaging/
│   └── README.txt                       # README для архівів релізу
├── pom.xml                              # Maven-конфігурація
├── README.md
├── RELEASE.md                           # інструкції до релізу
└── src/
    ├── main/
    │   ├── java/ua/kpi/musicplayer/
    │   │   ├── Launcher.java            # точка входу
    │   │   ├── MusicPlayerApplication.java
    │   │   ├── audio/
    │   │   │   ├── engine/SimpleAudioPlayer.java
    │   │   │   ├── equalizer/Equalizer.java
    │   │   │   ├── metadata/AudioMetadataReader.java
    │   │   │   └── queue/
    │   │   │       ├── PlaybackQueue.java
    │   │   │       ├── TrackCursor.java
    │   │   │       └── QueueTrackCursor.java
    │   │   ├── config/AppConfig.java
    │   │   ├── model/
    │   │   │   ├── Track.java
    │   │   │   ├── Playlist.java
    │   │   │   ├── RadioStation.java
    │   │   │   ├── PlayerSnapshot.java
    │   │   │   ├── MediaInfoFormatter.java
    │   │   │   └── MediaSummaryFormatter.java
    │   │   ├── radio/RadioBrowserClient.java
    │   │   ├── repository/
    │   │   │   ├── TrackStorage.java
    │   │   │   └── PlayerSnapshotStorage.java
    │   │   ├── service/TrackCatalogService.java
    │   │   ├── sync/
    │   │   │   ├── LibrarySyncService.java
    │   │   │   ├── TrackSyncClient.java
    │   │   │   ├── TrackSyncResult.java
    │   │   │   ├── TrackUploadResult.java
    │   │   │   ├── PlaylistSyncClient.java
    │   │   │   └── PlaylistSyncResult.java
    │   │   ├── util/RetryPolicy.java
    │   │   ├── view/
    │   │   │   ├── MainView.java
    │   │   │   ├── MainViewContext.java
    │   │   │   └── component/
    │   │   │       ├── LibraryPane.java
    │   │   │       ├── RadioPane.java
    │   │   │       ├── EqualizerPane.java
    │   │   │       ├── PlayerControlBar.java
    │   │   │       └── ViewSupport.java
    │   │   └── viewmodel/
    │   │       ├── MusicPlayerViewModel.java
    │   │       ├── PlayerState.java
    │   │       └── PlayerStateListener.java
    │   └── resources/ua/kpi/musicplayer/view/
    │       ├── styles.css
    │       └── styles-light.css
    └── test/java/ua/kpi/musicplayer/
        ├── audio/
        │   ├── equalizer/EqualizerTest.java
        │   └── queue/QueueTrackCursorTest.java
        ├── config/AppConfigTest.java
        └── repository/PlayerSnapshotStorageTest.java
```

`target/` і `../dist/` створюються під час збірки.

