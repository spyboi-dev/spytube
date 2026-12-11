<p align="center">
  <img src="8-SPYTube-gold-crescent-HD.png" width="140" alt="SPYTube logo" />
</p>

<h1 align="center">SPYTube</h1>

<p align="center">
  Android streaming client for movies, series, anime, and live TV.<br>
  Kotlin and Jetpack Compose, Hindi-first playback.
</p>

<p align="center">
  <a href="https://spytube.in"><img src="https://img.shields.io/badge/Web-spytube.in-E50914?style=flat-square" alt="SPYTube Web" /></a>
  <a href="https://t.me/SPYxTube"><img src="https://img.shields.io/badge/Telegram-Channel-0088cc?style=flat-square&logo=telegram" alt="Telegram" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/spyboi-dev/spytube?style=flat-square" alt="License" /></a>
</p>

## Features

- **Catalog**: TMDB-backed home, movies, series, and search with Hindi audio first.
- **Player**: Media3 ExoPlayer with gesture controls (brightness, volume, seek), multi-server sources with automatic failover, and per-episode resume.
- **Downloads**: offline downloads with quality selection and resume.
- **Live TV**: in-app live channel streaming with EPG-style browsing.
- **Network**: OkHttp with DNS-over-HTTPS fallback and connection pooling.
- **UI**: cinematic dark catalog, liquid-glass navigation, AGSL shader effects, 120 Hz display support.

## Screenshots

<p align="center">
  <img src="4-home-optimized.jpg" width="145" alt="SPYTube Home screen" />
  <img src="5-movies-optimized.jpg" width="145" alt="SPYTube Movies screen" />
  <img src="6-livetv-optimized.jpg" width="145" alt="SPYTube Live TV screen" />
  <img src="7-download-quality-optimized.jpg" width="145" alt="SPYTube download quality options" />
</p>

## Tech stack

| Layer | Technology |
|---|---|
| Language | Kotlin, Java |
| UI | Jetpack Compose, XML Views |
| Player | Media3 ExoPlayer |
| Networking | OkHttp, Retrofit, DNS-over-HTTPS |
| Images | Coil |
| Data | TMDB API, SharedPreferences |
| Build | Gradle, JDK 17, compile SDK 36 |

## Build

```bash
git clone https://github.com/spyboi-dev/spytube.git
cd spytube
./gradlew assembleDebug
```

Release builds sign with a keystore supplied through environment variables: `SPYTUBE_KEYSTORE_PATH`, `SPYTUBE_KEYSTORE_PASSWORD`, `SPYTUBE_KEY_ALIAS`, `SPYTUBE_KEY_PASSWORD`.

## Project structure

```
app/src/main/java/com/spytube/app/
├── api/              Network layer (Retrofit, OkHttp, DoH, extractors)
├── models/           Data models, caches, download manager
├── services/         Download foreground service
├── adapters/         RecyclerView adapters
├── ui/
│   ├── components/   Cards, navigation, hero, shaders
│   ├── screens/      Compose screens (Home, Search, Downloads, Live TV)
│   └── theme/        Color tokens, typography
├── MainActivity.kt   App entry point
├── DetailActivity.java
├── PlayerActivity.kt
├── LivePlayerActivity.java
└── SplashActivity.kt
```

## Download

Android releases and the web app live at [spytube.in](https://spytube.in).

## Feedback

Open an [issue](https://github.com/spyboi-dev/spytube/issues) with the app version, Android version, and steps to reproduce.

## Disclaimer

SPYTube does not host, store, or distribute media content. Streams come from third-party sources; all rights belong to their respective owners. Copyright holders can request removal via [Telegram](https://t.me/Spyboi).

## License

MIT. See [LICENSE](LICENSE).
