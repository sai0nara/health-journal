# health-journal

Personal health journal app

# Allure report
```shell
./gradlew :app:allureServe
```

# Execute tests
```shell
 ./gradlew connectedAndroidTest
```

# Build apk
```shell
./gradlew assembleDist
```

# Install apk
```shell
 ./gradlew installDebug
```

# Setup the watch
On the watch, open Settings → About watch → Software information and tap Software version (or Build number on non-Samsung Wear OS watches) 7 times until Developer Options unlock.
Go to Settings → Developer options:
Turn on ADB debugging.
Open Wireless debugging and turn it On. Wait 15-30 seconds for the WiFi connection and turn it On again.
Tap Pair new device to display the 6-digit pairing code and <WATCH_IP>:<PAIRING_PORT>.

# Pair the watch
```shell
adb pair <WATCH_IP>:<CONNECTION_PORT>
```

# Install debug build
```shell
./gradlew :wear:installDebug
```