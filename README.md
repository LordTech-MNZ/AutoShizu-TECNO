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
4. Regresa a la pantalla principal. El inicio automático escanea el puerto local,
   usa el emparejamiento existente, reintenta hasta dos veces y comprueba Binder.
5. Ajustes > inicio al arrancar permite solicitar un intento después del desbloqueo,
   siempre que depuración inalámbrica siga activa. AutoShizu no activa ADB sin
   intervención, ni modifica sus tiempos de caducidad. Si el usuario detiene el
   servidor manualmente, se desactiva el inicio automático (reactivable en menú).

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
El APK debug está firmado para pruebas, no para distribución estable.
Pruebas físicas y compatibilidad de clientes pendientes.

## Licencia
Apache 2.0 (LICENSE). Véase UPSTREAM.md para atribución, documentación y las
restricciones sobre nombre, iconos, identificador y permisos.
Las modificaciones incluyen identidad propia, arte original aportado por el usuario,
inicio ADB autorizado, recuperación limitada, ajustes de batería y workflow.
