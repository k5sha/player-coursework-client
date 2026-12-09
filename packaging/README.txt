Music Player 1.0.0 — клієнт
============================

Windows
-------
1. Розпакуйте архів.
2. Запустіть MusicPlayer\MusicPlayer.exe.

Java не потрібна: у дистрибутиві є власний runtime.
Якщо Windows SmartScreen попереджає про невідомого видавця,
натисніть "Докладніше" → "Все одно запустити".

macOS
-----
1. Розпакуйте архів:
     tar -xzf MusicPlayer-1.0.0-macos-*.tar.gz
2. Запустіть MusicPlayer.app (подвійний клік або `open MusicPlayer.app`).

Якщо macOS блокує непідписаний застосунок, виконайте:
     xattr -dr com.apple.quarantine MusicPlayer.app
або відкрийте через правий клік → Open.

Linux
-----
1. Розпакуйте архів:
     tar -xzf MusicPlayer-1.0.0-linux-*.tar.gz
2. Запустіть:
     ./MusicPlayer/bin/MusicPlayer

Потрібні бібліотеки GTK 3 та ALSA (наприклад, libgtk-3-0, libasound2).

Сервер
------
За замовчуванням клієнт підключається до http://localhost:8080.
Змінити адресу можна кнопкою [Адреса] у верхній панелі або аргументом:
     --server.url=http://host:8080

Локальні дані
-------------
~/musicplayer.db                  — база бібліотеки та плейлистів
~/musicplayer-cache/              — кеш аудіофайлів із сервера
~/musicplayer-state.properties    — збережений стан плеєра

Детальніше: RELEASE.md у репозиторії.
