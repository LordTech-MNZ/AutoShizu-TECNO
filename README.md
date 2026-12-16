# AutoShizu TECNO — fork alpha

Derivado de [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku), revisión
`b844bc491f1790c72328e1a8e5b2349f8978f0ea` (archivo fuente entregado por el usuario).
Incluye los módulos originales manager, server, starter, shell y common.
No es la aplicación auxiliar anterior y no necesita instalar Shizuku oficial para ejecutar su propio servidor.

## Primer uso (Android 11+)

1. Instala el APK de la rama fork-rebuild. El identificador independiente es
   `org.autoshizu.tecno.fork`; puede coexistir con la aplicación auxiliar anterior.
2. En el menú, abre Ajustes de batería HiOS. Selecciona Sin restricciones si HiOS
   impide iniciar el servidor; comprueba también el inicio automático en HiOS.
3. Activa manualmente Depuración inalámbrica y realiza el emparejamiento de Android
   por código **una vez** desde AutoShizu. Se conservan las claves cifradas por
   Android Keystore; no se copian claves de otras aplicaciones.
4. El servidor arranca inmediatamente después de la vinculación. La tarjeta principal
   muestra el estado y el botón Conectar automáticamente; no se pide otro código
   por errores de descubrimiento.
5. AutoShizu consulta el puerto TLS publicado por Android cuando es legible,
   prueba el último puerto autenticado, usa NSD y una consulta DNS-SD local de
   respaldo. Solo intenta conectar a 127.0.0.1 mediante TLS. Si el firmware no
   publica el puerto, el botón Puerto de conexión permite introducir el puerto
   de la pantalla principal de Depuración inalámbrica (no el de vinculación).
6. La notificación persistente del monitor permite reconectar en segundo plano
   y pausar la automatización. Ajustes > inicio al arrancar permite iniciar
   tras el desbloqueo (habilitado por defecto). Android debe mantener activa la
   depuración inalámbrica; AutoShizu no activa ADB ni cambia la caducidad de la
   autorización sin intervención. HiOS puede impedir el monitor si restringe
   la batería o el inicio automático.
7. Si Android revoca la autorización o se pierde la clave, se requiere una nueva
   vinculación autorizada. Un error de puerto no implica perder el emparejamiento.

ADB es UID 2000, no root; el modo root requiere root legítimo preexistente.
La API y protocolo Binder originales se conservan internamente, pero el nuevo
identificador y permisos son distintos por las restricciones de marca de upstream.
ZArchiver y otros clientes existentes que buscan los identificadores oficiales
pueden requerir cambios del desarrollador cliente: **compatibilidad no garantizada**.
No se concede acceso arbitrario a /data/data.

## Compilar

GitHub Actions > Build AutoShizu fork. Selecciona fork-rebuild en Run workflow.
El workflow recupera el commit real de Shizuku-API indicado por el gitlink de la
revisión original; GitHub omite el contenido de submódulos en ZIP.
Para compilar localmente: `bash scripts/prepare-api.sh`, JDK 21, Android SDK 36,
NDK 27.2.12479018, CMake 3.22.1; `./gradlew :manager:assembleDebug`.
El APK debug está firmado para pruebas, no para distribución estable; una firma de compilación distinta exige desinstalar la anterior y volver a vincular una vez. Para preservar la clave entre versiones, configura una clave de firma privada estable mediante signing.properties en un entorno seguro. No publiques el keystore ni contraseñas.
CI ejecuta pruebas JVM del parser DNS-SD, además de ensamblar y verificar el APK.
Pruebas físicas y compatibilidad de clientes pendientes.

## Licencia
Apache 2.0 (LICENSE). Véase UPSTREAM.md para atribución, documentación y las
restricciones sobre nombre, iconos, identificador y permisos.
Las modificaciones incluyen identidad propia, arte original aportado por el usuario,
inicio ADB autorizado, recuperación limitada, ajustes de batería y workflow.
