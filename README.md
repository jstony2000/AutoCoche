# AutoCoche

App Android personal (Kotlin nativo) con un único botón grande para:

1. Activar **Bluetooth** y **Wi-Fi** (esperando a que ambos queden encendidos).
2. Conectar **siempre** con el **Bluetooth concreto** del aparato del coche **y** con su **red Wi-Fi concreta** (por ejemplo `car-WiFi-XXX`), verificando que la conexión Wi-Fi se haya completado a nivel de sistema (compatible con Android Auto inalámbrico).
3. Esperar los segundos configurados a que arranque **Android Auto**.
4. Lanzar tu **app de música preferida** (Amazon Music, Spotify, YouTube Music, etc.) o reproducir directamente una **carpeta local del móvil** con controles integrados.

## Cómo descargar e instalar el APK en tu Realme GT 7 Pro

1. Entra en la pestaña **Actions** de GitHub → última ejecución de **Build AutoCoche APK** → descarga el artefacto **AutoCoche-APK** (`AutoCoche.apk`).
2. Pasa `AutoCoche.apk` a tu Realme (o descárgalo directamente desde el navegador del móvil) y tócalo para instalarlo.
   - **Nota sobre actualizaciones (desde v1.4.0):** el APK se firma siempre con la misma clave persistente (`app/autocoche.keystore`), por lo que a partir de **v1.4.0** todas las actualizaciones futuras se instalarán directamente encima **sin desinstalar** y conservando tu Bluetooth, Wi-Fi y apps guardadas.
3. Abre **AutoCoche**, configura una sola vez:
   - Pulsa **Elegir Bluetooth** para seleccionar el aparato del coche.
   - Pulsa **Buscar Wi-Fi** (o escribe el nombre, ej. `car-WiFi-XXX`) y su clave, y pulsa **Guardar red** una sola vez para registrarla en Android.
   - Opcionalmente usa **Exportar / Importar** en la tarjeta **Copia de seguridad** para guardar tus ajustes en un archivo `.json`.
4. Al subir al coche solo pulsa el botón grande **CONECTAR COCHE**.
