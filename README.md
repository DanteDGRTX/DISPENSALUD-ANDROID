# Dispensalud Android

Prototipo funcional para el seguimiento de pacientes, tratamientos y dosis.
Interfaz en español con Kotlin, Jetpack Compose y Material 3 en modo oscuro.
Incluye autenticación real, datos separados por cuenta y sincronización con
Firebase Firestore. Funciona sin dispensador físico.

La versión integrada se conserva en **`feature/codex-data`**, con la etiqueta
anotada **`prototipo-funcional-v1`**. La rama predeterminada del repositorio puede
seguir mostrando una entrega anterior; utiliza la rama o etiqueta indicada.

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
  foto local opcional. Las fotos no se suben a Firebase.
- **Tratamientos:** creación y edición de medicamento, dosis, horarios, fechas,
  compartimento y actividad; conservación del historial al desactivar.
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
git clone --branch feature/codex-data https://github.com/DanteDGRTX/DISPENSALUD-ANDROID.git
cd DISPENSALUD-ANDROID
```

Para consultar exactamente esta versión guardada:

```powershell
git switch --detach prototipo-funcional-v1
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
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

APK local: **`app/build/outputs/apk/debug/app-debug.apk`**.
En el equipo de desarrollo: `D:\dispensalud-codex\app\build\outputs\apk\debug\app-debug.apk`.
Instálalo como actualización para conservar los datos; no hace falta desinstalar.
La etiqueta guarda el código fuente, sin incorporar el APK al historial de Git.
Las [Releases anteriores](https://github.com/DanteDGRTX/DISPENSALUD-ANDROID/releases)
pueden contener otros APK; esta actualización no crea ni modifica una Release.

## Pruebas y validación

| Validación de la versión integrada | Resultado |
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
- **IA:** escaneo/OCR de recetas y asistencia inteligente; sin integración en esta versión.
- **Play Store:** preparación de firma de distribución, políticas y privacidad,
  pruebas de publicación y entrega en Google Play. Esta versión es un APK debug local.

El registro manual y las métricas son informativos y no constituyen una evaluación clínica.

## Documentación

- [Versión integrada: contratos, agenda, registro manual y prueba](INTEGRATED_VERSION.md)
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
