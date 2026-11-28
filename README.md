# BoxDrop

**BoxDrop** — программа для передачи файлов с компьютера на Android TV-бокс.

## Как это работает

- **TV-бокс:** приложение BoxDrop работает как FTP-сервер (порт и пароль можно настроить в приложении).
- **Компьютер:** отправка файла через FTP (например, через Total Commander — у него встроенный FTP-клиент).

## Сборка APK

GitHub Actions (`.github/workflows/build-apk.yml`) собирает APK при пуше в ветку `main`.

## Установка APK на TV

1. Скачать APK из последнего релиза в GitHub.
2. Установить через ADB: `adb install BoxDrop-release.apk`.
3. Разрешить установку неизвестных приложений.

## Настройка

1. Установить приложение на TV.
2. В приложении задать порт и пароль, нажать «Start FTP server».
3. На компьютере подключиться через Total Commander:
   - Network → Connect to FTP server → Add.
   - Host: IP-адрес TV, Port: порт из приложения, User/Password: из приложения.

## Документация

- [Настройка FTP-сервера на ТВ](SETUP-TV-FTP-SERVER.md)
- [Настройка отправки с ПК через Total Commander](SETUP-PC-FTP-CLIENT.md)
