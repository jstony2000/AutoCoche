# AGENTS.md — AutoCoche

## Idioma y comunicación
- Responder siempre en **español** en explicaciones, planes y resúmenes, salvo que el usuario pida otro idioma.

## Descripción del proyecto
App Android personal en Kotlin (`com.jstony.autocoche`) para conectar el coche mediante Bluetooth/Wi-Fi/USB, gestionar perfiles de vehículos (DS4 / Peugeot 3008), Android Auto, reproducción de música y copias de seguridad en Drive.

- **Stack:** Kotlin, Android Gradle Plugin, JDK 17, Gradle 8.9.
- **SDK:** `compileSdk = 35`, `minSdk = 26`, `targetSdk = 28`.

## Invariantes críticos (NO romper)
1. **Mantener `targetSdk = 28`:** No subir `targetSdk` sin aprobación explícita. Es intencionado para permitir activar Wi-Fi y Bluetooth directamente en una app personal (APK) manteniéndose instalable en Android 15/16 sin ADB.
2. **Firma fija obligatoria (`app/autocoche.keystore`):** No reemplazar, borrar ni regenerar `app/autocoche.keystore`. Todas las compilaciones se firman con esa clave para actualizar el APK encima sin perder configuración. La CI verifica el SHA-256 (`A2:1D:ED:...`).
3. **CI y publicación automática en `main`:** Cada `push` a `main` ejecuta `.github/workflows/build-apk.yml` (`gradle test`, `gradle assembleRelease`, verificación del certificado, generación de `version.json` y creación automática de una **GitHub Release**). Usa ramas y Pull Requests para cambios en progreso o solo documentación.

## Rutas clave
- `app/src/main/java/com/jstony/autocoche/`:
  - `MainActivity.kt`, `VehicleProfileManager.kt`, `VehicleButtonController.kt`
  - `CarConnectionManager.kt`, `CarBluetoothReceiver.kt`, `MusicPlayerService.kt`, `PlaylistShareParser.kt`
  - `AppUpdater.kt`, `BackupManager.kt`, `CloudBackupClient.kt`, `CloudBackupCodec.kt`, `FormValidator.kt`
- `app/build.gradle.kts` — Configuración de compilación, firma y versionado.
- `.github/workflows/build-apk.yml` — Pipeline de CI y GitHub Releases.
- `cloud/google-apps-script/AutoCocheBackup.gs` — Script de respaldo en Google Drive.

## Verificación
- Tests unitarios: `gradle test` (o `./gradlew test` si hay wrapper local).
- Compilación: `gradle assembleRelease` o `gradle assembleDebug`.

## Seguridad
- Este repositorio es **público**. Nunca commitear contraseñas de keystore distintas a los valores por defecto documentados, tokens OAuth, ni secretos personales; usar *Network secrets* o *Environment variables* en Antigravity.
