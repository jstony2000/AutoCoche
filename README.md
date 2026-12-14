# AutoCoche

App Android personal (Kotlin nativo) con un único botón grande para:

1. Activar **Bluetooth** y **Wi-Fi** (esperando a que ambos queden encendidos).
2. Conectar **siempre** con el **Bluetooth concreto** del aparato del coche **y** con su **red Wi-Fi concreta** (por ejemplo `car-WiFi-XXX`), verificando que la conexión Wi-Fi se haya completado a nivel de sistema (compatible con Android Auto inalámbrico).
3. Esperar los segundos configurados a que arranque **Android Auto**.
4. Lanzar tu **app de música preferida** (Amazon Music, Spotify, YouTube Music, etc.) o reproducir directamente una **carpeta local del móvil** con controles integrados.

## Cómo instalar y actualizar en tu Realme GT 7 Pro

1. **Instalación directa sin ZIP:** entra en **Releases** de GitHub (`https://github.com/jstony2000/AutoCoche/releases/latest`) y descarga directamente `AutoCoche.apk` (también sigue disponible en **Actions** → **AutoCoche-APK**).
2. **Actualizaciones desde la propia app (v1.5.0+):**
   - Todas las compilaciones se firman obligatoriamente con `app/autocoche.keystore` (verificado por SHA-256 en CI) y con `versionCode` siempre creciente automáticamente.
   - Al abrir **AutoCoche** (o pulsar **Buscar actualización**), la app comprueba la última release, descarga `AutoCoche.apk`, verifica que la firma coincide y abre el instalador de Android para actualizar encima **sin desinstalar y conservando Bluetooth, Wi-Fi y apps guardadas**.
3. Configura una sola vez:
   - Pulsa **Elegir Bluetooth** para seleccionar el aparato del coche.
   - Pulsa **Buscar Wi-Fi** (o escribe el nombre, ej. `car-WiFi-XXX`) y su clave, y pulsa **Guardar red** una sola vez para registrarla en Android.
   - Opcionalmente usa **Exportar / Importar** en **Copia de seguridad** para guardar tus ajustes en un `.json`.
4. Al subir al coche solo pulsa el botón grande **CONECTAR COCHE**.
