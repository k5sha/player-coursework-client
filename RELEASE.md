# 🎵 Music Player 1.0.0

Клієнт музичного плеєра на JavaFX 25 для **Windows**, **macOS** і **Linux**.
Працює автономно (локальна бібліотека + кеш) і синхронізується з
[`player-coursework-server`](https://github.com/k5sha/player-coursework-server), якщо той доступний.

## 📦 Що в релізі

| Платформа | Файл | Формат |
|---|---|---|
| Windows | `MusicPlayer-1.0.0-windows-X64.zip` | готовий app-image з вбудованою Java |
| macOS (Apple Silicon) | `MusicPlayer-1.0.0-macos-ARM64.tar.gz` | `MusicPlayer.app` з вбудованою Java |
| macOS (Intel) | `MusicPlayer-1.0.0-macos-X64.tar.gz` | `MusicPlayer.app` з вбудованою Java |
| Linux | `MusicPlayer-1.0.0-linux-X64.tar.gz` | app-image з вбудованою Java |

Java для запуску **не потрібна** — runtime входить до складу кожного пакета.

## 🚀 Як запустити

### Windows

1. Завантажте `MusicPlayer-1.0.0-windows-X64.zip` і розпакуйте у будь-яку папку.
2. Запустіть `MusicPlayer\MusicPlayer.exe`.

Якщо SmartScreen попереджає про невідомого видавця:
«Докладніше» → «Все одно запустити».

### macOS

```bash
tar -xzf MusicPlayer-1.0.0-macos-*.tar.gz
open MusicPlayer.app
```

Якщо система блокує непідписаний застосунок:

```bash
xattr -dr com.apple.quarantine MusicPlayer.app
open MusicPlayer.app
```

або відкрийте `MusicPlayer.app` через правий клік → **Open**.

### Linux

```bash
tar -xzf MusicPlayer-1.0.0-linux-*.tar.gz
./MusicPlayer/bin/MusicPlayer
```

Потрібні системні бібліотеки GTK 3 та ALSA, наприклад:

```bash
# Debian / Ubuntu
sudo apt install libgtk-3-0 libasound2

# Fedora
sudo dnf install gtk3 alsa-lib
```

## ⚙️ Підключення до сервера

За замовчуванням клієнт звертається до `http://localhost:8080`.
Адресу можна змінити:

- кнопкою **[Адреса]** у верхній панелі клієнта;
- аргументом командного рядка:

```bash
MusicPlayer --server.url=http://192.168.1.10:8080
```

Без сервера клієнт працює локально; після відновлення зв'язку бібліотека
синхронізується у фоновому режимі.

## 🛠 Збірка з джерел

**Вимоги:** JDK 25, Apache Maven 3.10+.

### Windows (PowerShell)

```powershell
git clone https://github.com/k5sha/player-coursework-client.git
cd player-coursework-client
mvn -B -DskipTests package
# Готовий app-image: ..\dist\MusicPlayer
# Запуск: ..\dist\MusicPlayer\MusicPlayer.exe
```

Запуск у режимі розробки:

```powershell
mvn javafx:run
```

### macOS / Linux

```bash
git clone https://github.com/k5sha/player-coursework-client.git
cd player-coursework-client
mvn -B -DskipTests package

# macOS: ../dist/MusicPlayer.app
open ../dist/MusicPlayer.app

# Linux: ../dist/MusicPlayer
../dist/MusicPlayer/bin/MusicPlayer
```

Запуск у режимі розробки:

```bash
mvn javafx:run
```

Перевірка компіляції та тестів:

```bash
mvn test-compile
mvn test
```

> `jpackage` входить до JDK 25. Для збірки на кожній ОС потрібен відповідний
> JDK; кросплатформна збірка app-image не підтримується.

## 📁 Локальні дані

| Шлях | Призначення |
|---|---|
| `~/musicplayer.db` | SQLite-база: треки, плейлисти, зв'язки |
| `~/musicplayer-cache/` | кеш аудіофайлів, завантажених із сервера |
| `~/musicplayer-state.properties` | збережений стан плеєра |

## ✅ Швидка перевірка

1. Запустіть сервер (`run-server.bat` / `./run-server.sh`).
2. Запустіть клієнт.
3. Переконайтеся, що індикатор сервера показує **онлайн**.
4. Додайте трек у бібліотеку та відтворіть його.

Детальніше про проєкт — у [README.md](README.md).
