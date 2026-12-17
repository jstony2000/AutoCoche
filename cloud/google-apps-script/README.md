# Backup en Google Drive para AutoCoche (2 minutos)

Con este pequeño script de Google Apps Script tendrás copias automáticas en **tu Google Drive** (carpeta `AutoCoche Backups`) con **perfiles separados** para cada persona:
- `AutoCoche-tony.json`
- `AutoCoche-vane.json`

Así ni tú ni Vane os pisáis vuestras apps de música o playlists, y además ella puede copiar tus coches (DS4 y 3008) y tus playlists en un toque.

---

## 1. Crear el script en Google Drive (solo una vez, Tony)

1. Entra en [script.google.com](https://script.google.com) con tu cuenta de Google.
2. Pulsa **Nuevo proyecto**.
3. Borra el código de ejemplo (`myFunction`) y pega todo el contenido de [`AutoCocheBackup.gs`](./AutoCocheBackup.gs).
4. En la línea superior cambia la clave secreta por una tuya (por ejemplo una frase o contraseña de 8+ caracteres):
   ```js
   const SECRET_KEY = 'MiClaveSecreta2026';
   ```
5. Pulsa **Guardar** (Ctrl+S).

## 2. Publicarlo como Aplicación web

1. Arriba a la derecha pulsa **Implementar → Nueva implementación**.
2. En **Seleccionar tipo** (engranaje) elige **Aplicación web**.
3. Configura exactamente estos dos campos:
   - **Ejecutar como:** `Yo (tu@gmail.com)`
   - **Quién tiene acceso:** `Cualquier persona` *(es seguro porque todas las peticiones exigen tu `SECRET_KEY`)*
4. Pulsa **Implementar**, autoriza los permisos de Google Drive la primera vez (si sale *"Google no ha verificado esta aplicación"*, pulsa **Configuración avanzada → Ir a ...**).
5. Copia la **URL de la aplicación web** (termina en `/exec`).

> **Importante:** usa la URL que termina en **`/exec`**, no la del editor (`/edit`).

## 3. Activar en tu AutoCoche y en el móvil de Vane

1. En **tu móvil**: abre **AutoCoche → Copia de seguridad → Configurar nube (Google Drive)**.
   - Perfil: `Tony`
   - Pega la URL `/exec` y tu `SECRET_KEY`.
   - Pulsa **Probar y guardar** y sube tu primera copia.
2. Para **Vane (10 segundos)**:
   - En tu AutoCoche pulsa **Invitar** y envíaselo por WhatsApp.
   - Ella abre el enlace o copia el mensaje, abre **AutoCoche → Pegar invitación** (con su perfil `Vane`), y puede copiar al instante el **DS4**, el **3008** y las **playlists** que quiera sin tocar tus ajustes personales.
