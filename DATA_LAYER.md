# Dispensalud: datos e integración

Trabajo en `feature/codex-data`, sin fusionar la rama de interfaz.

## Compilación

Se conservan AGP 9.3.3, Gradle 9.5.0, Kotlin/Compose 2.2.10, SDK 37 y minSdk 24 del proyecto base.
AGP 9 utiliza Kotlin integrado: no se agrega `org.jetbrains.kotlin.android` ni kapt.
Se añaden KSP 2.3.9, Hilt 2.59.2, Room 2.8.4, Retrofit 2.11.0,
coroutines 1.10.2 y lifecycle-viewmodel con la misma versión del lifecycle existente.
`java.time` utiliza core library desugaring para Android 24 y 25.
Retrofit queda disponible para una integración posterior: esta etapa no crea clientes HTTP,
URL base, credenciales, permisos de Internet ni servicios de IA.

Referencias de compatibilidad:
- https://developer.android.com/build/migrate-to-built-in-kotlin
- https://github.com/google/ksp/releases/tag/2.3.9
- https://github.com/google/dagger/releases/tag/dagger-2.59.2
- https://developer.android.com/jetpack/androidx/releases/room#2.8.4

En este equipo se encontró el SDK en `C:/Users/Admin/AppData/Local/Android/Sdk`.
`local.properties` se configura localmente y está excluido de Git. Se usa el JDK de Android Studio:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

## Persistencia y conservación

Room v1 exporta su esquema en `app/schemas`. Cada actualización del esquema debe aumentar
la versión y añadir una migración explícita y probada. No se habilitan migraciones destructivas,
`REPLACE` ni borrado en cascada. Los insert fallan ante duplicados; los update no crean filas.
Las claves foráneas restringen el borrado de padres; la clave compuesta de una dosis impide
asignarla al paciente de otro tratamiento. Una dosis por tratamiento e instante programado;
un dispositivo por paciente. Las relaciones con listas se consultan mediante `@Transaction`.
Los valores persistidos desconocidos o malformados producen error, nunca valores por defecto.

## Convenciones de dominio

- Identificadores: cadenas de 1 a 128 caracteres ASCII alfanuméricos, guion o guion bajo,
  empezando con alfanumérico. Los nuevos registros usan UUID; `demo-*` se reserva para fixtures.
- Instantes: `Instant` UTC, persistidos como epoch **milisegundos**; se rechaza precisión mayor.
  Fechas de tratamiento: `LocalDate` persistida como epoch-day. Fin inclusivo.
- Zona de negocio inyectada: `America/Lima`, independiente de la zona del teléfono.
  Horarios: `List<LocalTime>` sin segundos, sin duplicados; almacenamiento ISO separado por comas.
  Rangos del historial: días locales inclusivos, convertidos a `[inicio, día posterior al fin)`.
- Rotor: 28 compartimentos, numerados **1..28**, sin índices de base cero. Stock entero no negativo;
  ausencia de una clave significa stock desconocido, no cero. Batería: entero 0..100.
- Modelos validan sus invariantes al construir/copiar: edad 0..130, textos requeridos,
  rangos temporales, stock y coherencia entre estado de dosis y hora real.
  `TAKEN`/`LATE` requieren hora real; `PENDING`/`MISSED` no la tienen. `LATE` es posterior al horario.
  Estos estados se registran explícitamente; no se infiere una toma ni una omisión por el reloj.
- Mappers realizan copia defensiva de listas/mapas al cruzar dominio y persistencia.
  Las colecciones recibidas por los modelos se deben tratar como inmutables.
- `AppResult.Success` y `AppResult.Failure(AppError)` transportan resultados tipados.
  La cancelación de coroutines se propaga siempre.

## Repositories y fuente remota

Las cinco interfaces viven en `domain/repository`; las implementaciones `Room*Repository`
usan Room como fuente observable de verdad. Cada escritura devuelve `AppResult<Unit>`.
Las lecturas devuelven `Flow<AppResult<T>>`, incluyendo errores de persistencia/mapeo.
Se distinguen validación, registro ausente, conflicto, almacenamiento y error remoto.
No se captura `CancellationException` como fallo de negocio ni se capturan errores fatales de JVM.

`RemoteDataSource` solo define la sincronización del dispositivo por ahora.
`DemoRemoteDataSource` es un eco local del estado recibido con nueva fecha de sincronización;
no comprueba conectividad, stock ni batería reales. Se usa exclusivamente como demostración.
`DeviceRepository.refresh` valida identidad y antigüedad del resultado y lo guarda en Room;
una falla remota no borra el último estado local. Los demás registros son locales en esta etapa.
No se implementa despacho de pastillas, notificaciones, planificación automática ni llamadas de IA.
Editar un tratamiento conserva sus dosis históricas; no genera ni borra eventos automáticamente.

## Inyección

`DispensaludApplication` está registrada con `@HiltAndroidApp` en el manifest.
`DataModule` proporciona database, seis DAOs, reloj UTC y zona de negocio.
`RepositoryModule` enlaza las cinco interfaces y la fuente remota de demostración.
La database no permite consultas bloqueantes en el hilo principal.

## Demostración temporal

`Application.onCreate` ejecuta `DemoDataSeeder.seed()` en IO, sin bloquear la Activity.
`demoInitialization: StateFlow<AppResult<Boolean>?>` permite consultar la inicialización:
null mientras carga, `Success(true)` al insertar, `Success(false)` si ya existía o `Failure`.
Los fallos se registran sin datos del paciente y no provocan una excepción sin manejar al arrancar.

El seeder consulta y escribe `demo-v1` en la misma transacción Room que los fixtures.
Llamadas repetidas o concurrentes no duplican filas ni sobrescriben ediciones posteriores.
Un conflicto con datos existentes revierte toda la transacción y permite reintentar.
No se vuelve a sembrar cada día ni cada vez que se observa un Flow.

Escenario canónico: reloj de prueba **2026-11-13 11:30 America/Lima**.
Juan tiene cinco dosis (08:00, 10:00, 11:00, 12:00, 20:00), las primeras tres tomadas;
la próxima es 12:00. Dispositivo conectado con batería 85%, y alertas de stock bajo y
omisión histórica ficticia. Los textos y el medicamento son datos de demostración, sin pauta clínica.

Con reloj real se usa el día local actual si ya son las 11:00; antes de esa hora se usa
el día anterior, para evitar tomas registradas en el futuro. Pasadas las 12:00, la siguiente
pendiente futura será 20:00; pasadas las 20:00 no habrá próxima dosis futura en estos fixtures.
Al reabrir otro día se conserva el día original. La dosis pendiente vencida sigue en historial
y no se presenta como futura. Cambiar el reloj para una demostración se hace reemplazando el
binding de `Clock` de Hilt; el binding de producción siempre usa la hora real.

## Contrato público de ViewModel

Todos usan `UiState<T>` sellado: `Loading`, `Success(data: T)`, `Empty`, `Error(error: AppError)`.
Todos exponen `uiState: StateFlow<UiState<T>>` y `retry(): Unit`.
Dashboard, Patients, Treatment y Alerts también exponen
`operationState: StateFlow<UiState<Unit>>` para escrituras/sincronización, inicialmente `Empty`.
Durante una escritura, las nuevas solicitudes de escritura se ignoran hasta terminar;
la UI debe deshabilitar el botón cuando `operationState` sea `Loading`.
Los errores de escritura no reemplazan la lista que ya estaba visible.

| ViewModel | T de uiState | Funciones específicas |
|---|---|---|
| DashboardViewModel | DashboardData | `selectPatient(patientId: String?)`, `syncDevice()` |
| PatientsViewModel | List<Patient> | `addPatient(nombre: String, edad: Int, contactoEmergencia: String, foto: String? = null, notas: String = "")` |
| TreatmentViewModel | List<Treatment> | `selectPatient(patientId: String?)`, `createTreatment(patientId: String, medicamento: String, dosis: String, horarios: List<LocalTime>, compartimento: Int, fechaInicio: LocalDate, fechaFin: LocalDate? = null, activo: Boolean = true)`, `updateTreatment(treatment: Treatment)` |
| HistoryViewModel | HistoryData | `setFilters(patientId: String? = null, desde: LocalDate? = null, hasta: LocalDate? = null, estado: DoseStatus? = null)`, `clearFilters()` |
| AlertsViewModel | List<AppAlert> | `selectPatient(patientId: String?)`, `markRead(alertId: String)` |

Todas las funciones anteriores devuelven `Unit`; resultados asíncronos se observan en sus StateFlow.
Las validaciones realizadas desde funciones de la UI se convierten en `Error`.
Al construir un `Treatment` para editar, el formulario debe validar/capturar los errores del modelo.
Las listas usan `Empty` cuando no tienen filas; Dashboard usa `Empty` cuando no hay pacientes.
Si hay paciente pero faltan datos asociados, devuelve `Success` con listas vacías y dispositivo/próxima dosis null.
Dashboard selecciona el primer paciente del orden del repository si `patientId == null`.
Un identificador seleccionado inexistente produce `NOT_FOUND`.

`DashboardData` contiene paciente, próxima dosis pendiente futura de tratamiento activo,
dosis del día local, dispositivo y las cinco alertas más recientes.
La selección de próxima dosis usa `fechaHoraProgramada >= reloj`, con desempate por id,
e incluye días futuros, sin convertir dosis vencidas en futuras ni generar dosis nuevas.

`HistoryData` contiene dosis ordenadas de más reciente a más antigua y `Adherence`.
Los filtros de paciente y fechas delimitan el conjunto para adherencia. El filtro por estado
solo afecta la lista visible. Se cuentan como tomadas `TAKEN` y `LATE`; el denominador
son los eventos del conjunto cuyo horario ya llegó (`<= reloj`), incluidas pendientes vencidas.
Con denominador cero, `porcentaje` es null. No se presenta 0% si aún no hay oportunidades.
No equivale a una evaluación clínica; depende de los eventos registrados en el prototipo.

Las consultas usan `flatMapLatest` para cancelar filtros anteriores y `stateIn` con
`WhileSubscribed(5000)` para compartir una única colección entre consumidores.
Dashboard e History actualizan cálculos temporales cada 30 segundos mientras están suscritos,
incluido el cambio de día local. `retry()` reinicia el origen y actualiza el reloj inmediatamente.
Un cambio en filtros no crea colectores permanentes adicionales.

## Integración pendiente con la interfaz de Antigravity

No se ha modificado `MainActivity.kt`, `ui/`, `theme/` ni navegación. No se ha hecho merge.

1. Anotar la Activity con `@AndroidEntryPoint` e importar `dagger.hilt.android.AndroidEntryPoint`.
2. Obtener cada ViewModel mediante el owner de Activity o de pantalla que corresponda;
   por ejemplo `by viewModels<DashboardViewModel>()` en una Activity con Hilt, y pasarlo a Compose.
   Si se prefiere `hiltViewModel()` por destino de navegación, añadir primero su dependencia
   compatible en el version catalog; no instanciar los ViewModel manualmente en un Composable.
3. Añadir `androidx.lifecycle:lifecycle-runtime-compose` usando la misma versión de lifecycle
   para recoger `uiState` y `operationState` mediante `collectAsStateWithLifecycle()`.
   Renderizar las cuatro variantes y conectar `retry()` al botón de reintento.
4. Elegir el paciente con `selectPatient` o `HistoryViewModel.setFilters`, conectar formularios
   y mostrar validaciones de `operationState`. No llamar a crear/sincronizar desde recomposición.
5. Mostrar explícitamente que los datos/dispositivo son de demostración. Consultar
   `DispensaludApplication.demoInitialization` si se desea indicar carga/fallo inicial del seeder.
   Un fallo se puede reintentar llamando al seeder inyectado desde una coroutine controlada.
6. Conectar solo los eventos existentes; una futura generación periódica de dosis y la integración
   con hardware requieren un diseño separado y no están implementadas aquí.

Archivos compartidos modificados que deben revisarse al integrar:
`gradle/libs.versions.toml`, `build.gradle.kts`, `app/build.gradle.kts`,
`app/src/main/AndroidManifest.xml`. Conservar los plugins KSP/Hilt y el nombre de Application
al resolver conflictos. Los paquetes `data/`, `domain/`, `viewmodel/`, `di/`, la Application,
`app/schemas/`, pruebas y este documento son nuevos en esta rama.

## Claves futuras

Esta etapa no necesita claves ni activa BuildConfig. Si una integración posterior necesita una
clave de cliente, definirla solo en `local.properties` (excluido de Git), leer el archivo desde
Gradle con `java.util.Properties` y `rootProject.file("local.properties").inputStream().use { load(it) }`,
habilitar `android.buildFeatures.buildConfig = true` y declarar un `buildConfigField("String", ... )`
con el valor escapado como literal Java (barras y comillas). Consumirlo desde `BuildConfig` y
fallar de forma controlada si falta, sin imprimir su contenido. No versionar el archivo ni claves.
Una clave embebida en un APK es recuperable: los secretos de servidor deben quedarse en backend.
