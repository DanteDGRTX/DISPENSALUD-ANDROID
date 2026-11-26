# DispenSalud Android

Proyecto actual: `D:/dispensalud-antigravity`. Paquete `com.dante.dispensalud`,
versión `1.3.1-care-summary` (código 5), Kotlin, Compose Material 3, MVVM, Hilt,
coroutines, Room y Firebase Authentication/Firestore.

## Configurar y construir

Abra esta carpeta en Android Studio. Instale SDK 37 y las herramientas solicitadas
por el wrapper de Gradle; el proyecto declara daemon JDK 25 en
`gradle/gradle-daemon-jvm.properties`. El SDK se configura en `local.properties`,
excluido de Git. Las versiones están fijadas en el catálogo y los lockfiles.

Descargue `app/google-services.json` para la app Android `com.dante.dispensalud`
del proyecto Firebase `dispensalud-130f5`. Es configuración pública de cliente,
no una cuenta de servicio; queda excluida de Git. Use correo/contraseña con
verificación y las reglas existentes de propietario. No publique reglas o índices
de otro entorno para ejecutar pruebas locales.

```powershell
cd D:\dispensalud-antigravity
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
```

APK para instalar como actualización, conservando datos:
`D:/dispensalud-antigravity/app/build/outputs/apk/debug/app-debug.apk`.
Es un APK debug de pruebas; no es una publicación de Play Store.

## Recorrido y responsabilidad de los datos

La cuenta verificada abre una base Room por UID, sin importar datos de demo.
Pacientes, tratamientos, horarios, registros manuales y alertas mantienen sus IDs
y sincronizan con Firestore mediante cola durable, revisiones y bajas lógicas.
La demo usa otra base. Cerrar sesión revoca repositorios y ViewModels; la caché
persistente de cada UID permanece aislada para recuperar su trabajo offline.

Desde Inicio se elige un paciente; Pacientes permite crear/editar, Tratamientos
gestiona agenda y receta revisable, Historial registra explícitamente tomas u
omisiones, Alertas marca lecturas y Mi cuenta conserva preferencias y fotos.
El ViewModelStore pertenece a la sesión y sobrevive a la recreación de Activity.
Las vistas observan estado con ciclo de vida y envían acciones a ViewModels.
Las operaciones de fotos también pasan por ViewModel; la vista solo decodifica
imágenes locales para presentarlas y utiliza el selector de archivos de Android.

Room es la fuente de lectura. La sincronización se ejecuta con la app abierta;
no se prometen alarmas persistentes ni ejecución continua en segundo plano.
Los resultados manuales y ACCESS/SILENCED no verifican ingestión física.

Mi pastillero utiliza el mismo `/api/devices/v1/` de la web, con credencial de
usuario; la clave propia del ESP32 se muestra solo al crearla/renovarla. Tiene
cuatro casillas de acceso manual, sensores y recordatorios, sin motor ni batería
medida. Fechas de seguimiento y actividad usan `America/Lima`; se distingue hora
de observación desconocida y recepción. El circuito requiere prueba física con Luis.

## IA del panel y recetas

«Generar resumen con IA» obtiene los contadores actuales de los repositorios de
la cuenta: tratamientos activos, oportunidades vencidas del día, registros
TAKEN/LATE, MISSED, pendientes y alertas sin leer. Las futuras no cuentan como
incumplidas. Los cambios relevantes invalidan el resumen anterior; no se envía
una petición por recomposición. Hay caché en memoria hasta cinco minutos por
snapshot y un intervalo mínimo de sesenta segundos entre solicitudes.

`POST /api/ai/v1/care-summary/` recibe Bearer Firebase, patientId, requestId UUID,
fingerprint y snapshot. El servidor verifica la cuenta y propiedad del paciente.
Al proveedor solo envía contadores: sin IDs, nombres, contactos, fotos, textos de
medicamento ni fechas. El resultado contiene estado, modelo, generación y
fingerprint; una respuesta de otro snapshot/paciente/sesión se descarta.

La tarjeta muestra carga, espera, resultado fechado, datos insuficientes o error
con reintento. Usa los datos disponibles en el teléfono y lo indica: sincronizar
incorpora cambios de otros dispositivos. No inventa registros ni reemplaza un
error con texto presentado como IA. Las demás funciones siguen disponibles.
No diagnostica ni cambia dosis o tratamientos. La extracción de recetas conserva
su confirmación humana y su [contrato](AI_PRESCRIPTION_CONTRACT.md).

El origen de ambas API y fotos es `https://www.dispensalud.site`. Solo debug admite
`-PphotoApiBaseUrl=http://127.0.0.1:8004` o `http://10.0.2.2:8004` para pruebas;
el APK entregado debe reconstruirse sin esa opción. El proveedor se configura
exclusivamente en Django con `DISPENSALUD_AI_ENABLED`, `GEMINI_API_KEY` y
`DISPENSALUD_AI_MODEL`, o el mecanismo privado local del backend. Ninguna clave
del proveedor pasa a BuildConfig, recursos ni al APK.

La API de resumen quedó activada en la release `cps-ai-134f7b5d0fe6` del servidor
oficial. Salud HTTPS y rechazo sin token fueron comprobados; el recorrido Android
con el modelo real utilizó registros sintéticos en servicios locales aislados.

## Repetir pruebas de integración

La aceptación conjunta se ejecuta desde el repositorio web, con ambos APK
construidos y un AVD de pruebas aislado activo:

```powershell
cd D:\dispensalud-web
node web/tests/joint.product.mjs --android-root D:\dispensalud-antigravity --serial emulator-5560 --live-ai
```

El runner prepara cuentas y datos ficticios nuevos, inicia Django y dos JVM,
y usa el SDK Auth, la fábrica de sesión Room/sincronización y las pantallas
normales. El destino de Firestore Emulator solo puede construirse explícitamente
desde pruebas debug, con proyecto `demo-dispensalud-web` y loopback 8089;
la inyección normal sigue fijada al proyecto productivo. La clave del proveedor
permanece en el servidor web. Resultados y capturas: `D:/dispensalud-web/build/joint-verification/`.
Es una prueba de software/API con inferencia real; no del montaje físico.

Para comprobar solo equipos y fotos privadas, sin contar una inferencia omitida:

```powershell
cd D:\dispensalud-antigravity
node tools/test_mobile_services.mjs --web-root D:\dispensalud-web --serial emulator-5560 --output build/audit-four-courses/services
```

Ese comando ejecuta dos pruebas reales contra servicios locales aislados y
registra cero omisiones. `--live-ai` añade la prueba de inferencia del proveedor
y exige la credencial privada del servidor; entonces son tres pruebas.

Para reglas y sincronización Room/Firestore, con Node y Java disponibles:

```powershell
npm ci
npm run test:sync
```

Usa únicamente `demo-dispensalud-sync` y Firestore Emulator en 8088. Fuera de
ese entorno se omite deliberadamente una prueba JVM; no equivale a verificar
Firestore productivo. Las pruebas JVM/Robolectric y sus dobles se distinguen
de las instrumentadas y de los servicios externos en [la matriz](MOBILE_CRITERIA.md).

Con un emulador Android de prueba arrancado y los APK anteriores construidos:

```powershell
node tools/test_mobile_services.mjs --web-root D:\dispensalud-web --serial emulator-5560
```

El runner exige puertos 8004/8089/9098 libres, inicia servicios propios, migra una
BD aislada y usa cuentas ficticias locales. Comprueba alta/permisos del equipo y
subida/borrado de fotos desde ViewModel. `--live-ai` habilita explícitamente dos
inferencias reales con registros sintéticos guardados en Room; requiere la clave
privada del servidor o `GEMINI_API_KEY` y consume cuota. Sin ese indicador no
atribuye resultados al proveedor. La configuración del proyecto no cambia.

Registros e informes están en `build/mobile-audit/` y `app/build/reports/`, fuera
de Git. El runner detiene sus servicios y elimina sus redirecciones ADB.
La matriz registra qué se ejecutó, sus resultados y los límites de la entrega.
