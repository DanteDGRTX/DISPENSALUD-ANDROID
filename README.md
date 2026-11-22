# Dispensalud Android

Prototipo funcional para el seguimiento de pacientes, tratamientos y dosis.
Interfaz en español con Kotlin, Jetpack Compose y Material 3 en modo oscuro.
Incluye autenticación real, datos separados por cuenta y sincronización con
Firebase Firestore. Funciona sin dispensador físico.

Web pública: **https://www.dispensalud.site**. El repositorio personal es privado:
[DISPENSALUD-ANDROID](https://github.com/DanteDGRTX/DISPENSALUD-ANDROID), rama
principal **`master`**. La entrega de fotos privadas se identifica con la etiqueta
**`prototipo-fotos-privadas-20261116`**; las etiquetas y ramas anteriores se conservan.
Consulta [la entrega y su validación](PUBLICACION_PRIVADA.md) y el
[contrato de fotos](PRIVATE_PHOTOS.md).

## Funciones disponibles

- **Autenticación:** registro con correo y contraseña, verificación y reenvío de
  correo, inicio de sesión, recuperación, restauración y cierre de sesión.
- **Aislamiento por cuenta:** base Room propia por UID, operaciones y tareas
  revocadas al cambiar de sesión. Usuario/Cuidador es una preferencia de
  presentación y no concede acceso a otras cuentas.
- **Sincronización:** réplica privada en Firestore, cola durable, recuperación
  offline, reintentos, IDs estables, revisiones, bajas lógicas y resolución de
  conflictos. La cabecera muestra el estado real y permite actualizar o revisar.
- **Pacientes:** creación, búsqueda y edición; contacto de emergencia, notas y
  foto local opcional. Las URI antiguas se conservan y solo se suben por petición.
- **Fotos privadas de perfil y pacientes:** subida explícita a Django, lectura
  con token Firebase, sustitución/eliminación y caché privada por UID. La web y
  Android comparten referencias remotas; no se usa Firebase Storage ni base64 en
  Firestore. Los dibujos Usuario/Cuidador siguen siendo recursos de presentación.
- **Tratamientos:** creación y edición de medicamento, dosis, horarios, fechas,
  compartimento y actividad; conservación del historial al desactivar. Incluye
  flujo de extracción de borrador revisable de receta médica (`PrescriptionExtractionDraft`)
  mediante intermediario autenticado (`POST /api/ai/v1/prescriptions/extract/`),
  con estados de carga, cancelación, extracción parcial/incompleta, error con
  reintento, confirmación humana obligatoria de medicamento/dosis/horarios y
  alternativa de registro manual conservando el borrador. Ver
  [contrato del intermediario IA](AI_PRESCRIPTION_CONTRACT.md).
- **Agenda de dosis:** generación idempotente desde el momento actual para los
  próximos 7 días, horizonte configurable y zona `America/Lima`. Los cambios de
  agenda reconcilian pendientes futuros afectados sin inventar historial pasado.
- **Registro manual:** toma u omisión con confirmación explícita y procedencia
  visible. Las tomas requieren fecha y hora reales y no admiten futuro. No se
  marca una omisión automáticamente por el paso del tiempo.
- **Inicio e historial:** próxima dosis, eventos del día, progreso, filtros y
  adherencia. Las dosis futuras no cuentan en el denominador de oportunidades
  vencidas; las pendientes vencidas se distinguen de las omisiones confirmadas.
- **Alertas:** consulta, filtros y marcado como leídas de los registros existentes.
- **Demostración:** datos ficticios independientes, recursos de marca locales y
  barra curva. La demostración nunca se sincroniza con una cuenta real.

La sincronización trabaja **con la app abierta** y recupera la cola al volver a
abrirla. No se garantiza ejecución continua en segundo plano. La imagen del
PillBox Pro es de referencia: se mantiene **Sin dispositivo vinculado**, sin
inventar batería, stock, dispensación o ingestión verificada por hardware.

## Configuración y compilación

Paquete Android: `com.dante.dispensalud`. Android mínimo: API 24 (Android 7.0).
SDK de compilación: API 37. Room es la fuente de lectura; Hilt proporciona
repositorios y ViewModel de la sesión. Firebase usa BoM y version catalog.

```powershell
git clone --branch master https://github.com/DanteDGRTX/DISPENSALUD-ANDROID.git
cd DISPENSALUD-ANDROID
```

Para consultar exactamente esta versión guardada:

```powershell
git switch --detach prototipo-fotos-privadas-20261116
```

1. Abre el proyecto en Android Studio e instala el SDK API 37. Usa el JDK de
   Android Studio para iniciar el wrapper; la configuración del daemon de Gradle
   declara Java 25 mediante toolchains. Configura el SDK local desde Android
   Studio o en un `local.properties` propio, excluido de Git.
2. Configura la aplicación Android `com.dante.dispensalud` en Firebase. El proyecto
   de esta entrega es **dispensalud-130f5**, con Firestore **(default)** y plan Spark.
3. Coloca el archivo descargado de Firebase en **`app/google-services.json`**.
   Comprueba su package/applicationId. El archivo no se distribuye en este repositorio.
4. Habilita **Authentication → Correo/contraseña** y crea Firestore si preparas
   un proyecto nuevo. Revisa y publica **`firestore.rules`** únicamente en el
   proyecto elegido. Las reglas exigen propietario y correo verificado, validan
   campos y revisiones y prohíben borrados físicos y resurrección de bajas.
5. No se requieren índices compuestos adicionales; `firestore.indexes.json`
   conserva la configuración base. No reemplaces índices personalizados de otro
   entorno sin revisarlos. No se necesitan Blaze, Storage ni Functions.

```powershell
.\gradlew.bat testDebugUnitTest jacocoDebugUnitTestReport lintDebug assembleDebug
```

APK local: **`app/build/outputs/apk/debug/app-debug.apk`**.
En el equipo de desarrollo: `D:\dispensalud-codex\app\build\outputs\apk\debug\app-debug.apk`.
Instálalo como actualización para conservar los datos; no hace falta desinstalar.
La etiqueta guarda el código fuente, sin incorporar el APK al historial de Git.
La [Release de fotos privadas](https://github.com/DanteDGRTX/DISPENSALUD-ANDROID/releases/tag/prototipo-fotos-privadas-20261116)
distribuye el APK solicitado y su SHA-256 fuera del historial Git. Es un prototipo
debug de pruebas, no una versión Play Store. El origen predeterminado de la API de
fotos es `https://www.dispensalud.site`; la variante de validación y su compilación
se documentan en [PRIVATE_PHOTOS.md](PRIVATE_PHOTOS.md).

## Pruebas y validación

La entrega de fotos se probó localmente sobre código Android `0689ec0` y web
`3239f50`: 151 pruebas JVM/Robolectric declaradas, **150 correctas y una omitida**
(la integración que necesita Firestore Emulator); cero fallos. Dos pruebas
instrumentadas en Small_Phone, con navegador real, Django Windows y Auth/Firestore
Emulator, comprobaron perfil/paciente en ambos sentidos, sustitución, eliminación,
otra cuenta y persistencia después de detener/reinstalar el APK con `install -r`.
La segunda lectura se hizo sin conexión al servidor de fotos y conservó el archivo
local antiguo. `assembleDebug` y `assembleDebugAndroidTest` terminaron correctamente.

El **16 de noviembre de 2026 el usuario confirmó** que la versión de fotos privadas
ya estaba instalada en AWS y que la prueba manual Android ↔ web fue correcta.
Esta confirmación es distinta de las pruebas automatizadas locales: al publicar
en GitHub no se accedió ni modificó AWS, Firebase o el sitio desplegado. No se
afirma una nueva medición del servidor ni una auditoría remota.

Resultados anteriores conservados como historia del prototipo, sin repetirlos
durante esta publicación:

| Validación histórica de la versión integrada | Resultado |
|---|---|
| JVM, Room, ViewModel, navegación y Compose | **146 pruebas aprobadas**, sin fallos ni omisiones dentro de Emulator Suite |
| Reglas Firestore en Emulator Suite | **13 pruebas aprobadas**: propietario, cuenta ajena, anónimo, campos, agenda, registro manual y bajas |
| Integración REST con Firestore Emulator | Dos bases independientes: generación estable, intercambio de cambios, conflictos, aislamiento y bajas |
| Persistencia | Migraciones 1→3 y 2→3, cola/conflictos conservados, reinicio offline y recuperación sin duplicados |
| Pixel_10_Pro_XL | **5 pruebas instrumentadas aprobadas**: recorrido integrado en Room en memoria y componentes de interfaz |
| Compilación | `assembleDebug` y `assembleDebugAndroidTest`: **BUILD SUCCESSFUL** |
| Firebase real, diagnóstico previo | Descarga, subida, actualización remota, edición offline y reapertura verificadas en Pixel |
| Pruebas manuales posteriores | **El usuario confirmó que las pruebas entre dispositivos y cuentas terminaron correctamente**, antes de guardar esta versión |

Las pruebas automáticas locales no sustituyen las comprobaciones contra Firebase
real. La confirmación manual posterior procede del usuario; esta publicación no
repite ese recorrido ni modifica las reglas desplegadas. El rechazo de permisos
registrado durante la entrega inicial queda como evidencia histórica, no como
estado actual confirmado. Al preparar otro entorno deben publicarse las reglas
compatibles antes de sincronizar. Actualiza ambos dispositivos al APK integrado.

Para repetir reglas e integración local, instala Node.js y las dependencias del
lockfile y usa Java compatible con Firebase Emulator Suite:

```powershell
npm ci
npm run test:sync
```

Ese comando inicia únicamente Firestore Emulator en `127.0.0.1:8088`, con el
proyecto demo `demo-dispensalud-sync`, ejecuta reglas, pruebas JVM y compilación.
Ejecutando `testDebugUnitTest` fuera de Suite, la prueba de integración que requiere
ese emulador se omite deliberadamente. Informes locales: `app/build/reports/`.

Las pruebas instrumentadas y las de Firebase real son optativas; consulta los
recorridos documentados antes de ejecutarlas sobre una instalación con datos.
La prueba real de diagnóstico exige activación explícita y no crea cuentas.
No envíes contraseñas ni tokens por incidencias o por el chat.

## Pendientes

- **Hardware:** vinculación, comunicación con el dispensador, stock/batería
  medidos, dispensación y validación física. Ninguna de estas acciones está implementada.
- **Notificaciones y segundo plano:** alarmas del sistema y planificación
  persistente fuera del primer plano.
- **IA (extracción de borradores de receta):** flujo cliente Android, contrato
  del intermediario autenticado (`POST /api/ai/v1/prescriptions/extract/`),
  validación de esquemas, revisión humana obligatoria y pruebas locales con
  `MockWebServer`/Robolectric/Compose implementados. Queda pendiente desplegar
  el endpoint intermediario en el backend y configurar las credenciales privadas
  del proveedor de IA en el servidor para ejecutar inferencia real en vivo.
- **Play Store:** preparación de firma de distribución, políticas y privacidad,
  pruebas de publicación y entrega en Google Play. Esta versión es un APK debug local.

El registro manual y las métricas son informativos y no constituyen una evaluación clínica.

## Documentación

- [Versión integrada: contratos, agenda, registro manual y prueba](INTEGRATED_VERSION.md)
- [Contrato del intermediario autenticado de IA para recetas](AI_PRESCRIPTION_CONTRACT.md)
- [Fotos privadas: diagnóstico, API, caché y pruebas](PRIVATE_PHOTOS.md)
- [Publicación privada, instalación, actualización y reversión](PUBLICACION_PRIVADA.md)
- [Sincronización: cola, reglas y publicación](FIRESTORE_SYNC.md)
- [Firebase Auth: configuración y recorrido de acceso](FIREBASE_AUTH.md)
- [Aislamiento local por cuenta](LOCAL_ACCOUNTS.md)
- [Contrato de datos y ViewModel](DATA_LAYER.md)
- [Diagnóstico previo de Firebase real](REAL_FIREBASE_DIAGNOSTIC.md)
- [Presentación y perfiles Usuario/Cuidador](design/PRESENTATION_PROFILES.md)
- [Recursos originales de marca y PillBox Pro](design/BRAND_ASSETS.md)
- [Historial del prototipo](PROTOTYPE.md)

El repositorio contiene código, reglas, esquemas, recursos de la app y pruebas
con datos sintéticos. Contraseñas, tokens, cuentas de servicio, configuración
local de Firebase/SDK, datos reales de pacientes, bases de datos, archivos de
compilación y APK quedan fuera de Git.
