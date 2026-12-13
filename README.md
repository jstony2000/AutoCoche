# AutoCoche

App Android personal (Kotlin nativo) con un único botón grande para:

1. Activar **Bluetooth** y **Wi-Fi** (esperando a que ambos queden encendidos).
2. Conectar **siempre** con el **Bluetooth concreto** del aparato del coche **y** con su **red Wi-Fi concreta** (por ejemplo `car-WiFi-XXX`), verificando que la conexión Wi-Fi se haya completado a nivel de sistema (compatible con Android Auto inalámbrico).
3. Esperar los segundos configurados a que arranque **Android Auto**.
4. Abrir **Amazon Music** (o una playlist concreta) y lanzar **Play** automáticamente.

## Cómo descargar e instalar el APK en tu Realme GT 7 Pro

1. Entra en la pestaña **Actions** de GitHub → última ejecución de **Build AutoCoche APK** → descarga el artefacto **AutoCoche-APK** (`AutoCoche.apk`).
2. Pasa `AutoCoche.apk` a tu Realme (o descárgalo directamente desde el navegador del móvil) y tócalo para instalarlo.
3. Abre **AutoCoche**, configura una sola vez:
   - Pulsa **Elegir** para seleccionar el **Bluetooth** de tu aparato del coche.
   - Pulsa **Buscar Wi-Fi** (o escribe el nombre, ej. `car-WiFi-XXX`) y su clave, y pulsa **Guardar en Android** una sola vez para que Android guarde la red a nivel sistema.
4. A partir de ahí, al subir al coche solo pulsa el botón grande **CONECTAR COCHE**: comprobará Bluetooth y la Wi-Fi concreta (si Android 15 aún sigue enganchado al Wi-Fi de casa, abrirá automáticamente el panel rápido Wi-Fi para tocar la red y continuará solo en cuanto detecte la conexión).
