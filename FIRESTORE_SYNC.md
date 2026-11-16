# Sincronización por cuenta: contrato y publicación

> Versión funcional guardada: el usuario confirmó posteriormente las pruebas
> manuales correctas entre dispositivos y cuentas. Las menciones de reglas
> pendientes de este documento corresponden a las entregas originales. No se
> cambian reglas desplegadas durante la publicación en GitHub; para configurar
> otro entorno se sigue la sección de configuración del [README](README.md).

> Actualización del 16 de noviembre de 2026: se comprobó acceso, lectura,
> escritura, recuperación offline y persistencia contra Firestore real en Pixel
> con la cuenta del usuario. Ver [REAL_FIREBASE_DIAGNOSTIC.md](REAL_FIREBASE_DIAGNOSTIC.md).
> No se modificaron reglas desde esta ejecución. Las notas de publicación y
> ausencia de pruebas reales de abajo conservan el estado de la entrega inicial.

Implementada en `D:\dispensalud-codex`, rama `feature/codex-data`, sobre un
historial que incluye `3925546`. Git estaba limpio al comenzar. Se comprobó
`app/google-services.json`: proyecto **dispensalud-130f5**, aplicación Android
**com.dante.dispensalud**, database **(default)**. La entrega inicial no incorporó otra rama ni modificó UI. La integración autorizada
posterior incorpora `c5556e3` mediante el merge `e8b0c7e`; no se activa facturación.
Ver [contrato actualizado, agenda y reglas ampliadas](INTEGRATED_VERSION.md).

## Contrato de sincronización

Se conservan los métodos actuales de repositorios y ViewModels, `uiState`,
`operationState`, `AccountWorkspaceState` y su factory. `AccountDataSessionFactory`
conserva su constructor de tres argumentos para pruebas sin transporte;
Hilt utiliza el constructor con `AccountSyncFactory` y transporte real.

`AccountWorkspaceViewModel` añade:

| Contrato | Uso |
|---|---|
| `syncState: StateFlow<SyncState>` | Recoger con el ciclo de vida de la cuenta actual |
| `syncNow()` | Despertar el motor; no inicia servicio de segundo plano |
| `syncConflicts(): AppResult<List<SyncConflict>>` | Consulta suspendida; snapshots tipados local/remoto para revisar antes de elegir |
| `resolveSyncConflict(collection, id, resolution)` | `KEEP_LOCAL`, `USE_REMOTE` o `RECOVER_MANUAL`, decisión explícita de la persona |
| `deleteSyncedRecord(collection, id)` | Baja lógica persistente de datos clínicos |
| `syncOperationState: StateFlow<UiState<Unit>>` | Resultado local de resolver o dar de baja; no confirma envío al servidor |

Los mismos contratos están en `AccountWorkspaceState.Ready.session.sync`
como interfaz `AccountSync` (en producción no nula). No deben obtenerse desde
la base demo ni conservarse tras abandonar esa sesión. `SyncConflict` contiene
colección, ID, baja remota y valores tipados `PatientValue`, `TreatmentValue`,
`DoseValue`, `AlertValue` o `ProfileValue`; no exige parsear JSON en pantallas.
Las fotos siguen siendo locales y no forman parte del snapshot remoto.

`SyncState` ofrece `status`, `pendingCount`, `conflictCount`, `error` y
`lastSuccessMillis`. Este último es informativo y no decide conflictos.

| Estado | Significado |
|---|---|
| `INACTIVE` | Sin cuenta activa o motor pausado por segundo plano |
| `PENDING` | Hay cambios locales pendientes o todavía quedan cambios durante un envío |
| `SYNCING` | Descargando/aplicando/enviando; Room sigue alimentando la UI |
| `SYNCED` | Última ronda completa confirmada, sin pendientes ni conflictos |
| `ERROR` | Fallo de la ronda o conflictos que requieren revisión; no se borran datos |

Errores: `CONNECTION`, `AUTHENTICATION`, `PERMISSION`, `QUOTA`, `CONFLICT`,
`INVALID_DATA`, `STORAGE`. Un cambio de cuenta retira el estado anterior.
`syncOperationState` es independiente de los errores de sincronización remota:
una escritura local puede ser exitosa aunque no haya conexión.

La UI integrada recoge este estado en la cabecera de cuenta y permite reintento
y revisión de ambas versiones antes de resolver. `KEEP_LOCAL` se rechaza si el
servidor dio de baja el registro. Un resultado manual generado en conflicto con
una baja puede recuperarse explícitamente sin resucitar el documento remoto.
Las acciones solo se ejecutan por interacción de la persona.

## Estructura remota v1

```text
users/{firebaseUid}/patients/{patientId}
users/{firebaseUid}/treatments/{treatmentId}
users/{firebaseUid}/doseEvents/{doseId}
users/{firebaseUid}/alerts/{alertId}
users/{firebaseUid}/preferences/presentation
```

El documento padre `users/{uid}` no necesita existir. No se almacena correo,
contraseña, token, rol con permisos, datos del hardware ni archivos de fotos.
Cada documento contiene exactamente:

```text
ownerUid: string            // igual al UID de la ruta
id: string                 // igual al ID de la ruta; se conserva el ID local
schemaVersion: int = 1
revision: int >= 1          // incremento de uno por actualización
mutationId: string         // UUID de la mutación durable
deleted: bool              // tombstone, sin borrado físico
updatedAt: timestamp       // transformación REQUEST_TIME del servidor
body: map                  // campos del modelo, validados por colección
```

`body` de pacientes: nombre, edad, foto (siempre null), notas y contactoEmergencia.
Tratamientos: patientId, medicamento, dosis, horarios (lista de strings HH:mm,
únicos, 1–24), compartimento, fechaInicio/fechaFin (epoch-day), activo.
Dosis: patientId, treatmentId, fechaHoraProgramada/fechaHoraReal (epoch-ms), estado.
Alertas: patientId, tipo, mensaje, fecha (epoch-ms), leida.
Preferencia: profile, únicamente `Usuario` o `Cuidador`. Los alias locales
Familiar/Enfermera siguen normalizándose a Cuidador. No otorgan permisos.

## Room y cola durable

**Room es la fuente de lectura de la UI y de los cambios locales pendientes.**
Firestore conserva la réplica confirmada y arbitra las versiones entre equipos.
No se presentan respuestas de red directamente ni se sustituye Room por una
caché global de Firebase. La base por UID sigue usando el SHA-256 completo.

Room actual es **v3**: `MIGRATION_1_2` añade `sync_records`; `MIGRATION_2_3` añade
la metadata de agenda y registro manual conservando las filas y la cola. Se
exportan los esquemas 1, 2 y 3; se prueban las rutas 1→3 y 2→3, incluyendo
pendientes y conflictos existentes. La demo se migra sin exportar sus datos.

Cada escritura de los repositorios de **cuenta** confirma el dato y su entrada
de cola en la misma transacción Room. `sync_records` guarda colección/ID,
payload, baja, UUID de mutación, versión y updateTime conocidos del servidor,
pendiente y snapshot remoto de conflicto. Varias ediciones pendientes del mismo
ID se compactan a la última; nunca se crean IDs nuevos al reintentar.

En la primera ronda se incorporan filas locales sin metadata conservando sus
IDs y marcando pendientes en una transacción. Repetir la incorporación no cambia
la cola existente ni duplica filas. Si ya existe el mismo ID con contenido
equivalente en Firestore, se adopta su versión. Si difiere, se conserva como
conflicto. La marca demo-v1 y cualquier ID demo-* bloquean la sincronización;
no hay copia desde dispensalud.db hacia una cuenta.

La preferencia conserva su API síncrona SharedPreferences y añade observación
por UID. Se incorpora/reconcilia con Room antes de cada ronda. Un cierre entre
guardar la preferencia y encolarla se recupera leyendo la preferencia persistida
al reabrir. La aplicación de un perfil remoto usa compare-and-set para no
sobrescribir una selección local concurrente. El ViewModel observa los cambios.

## Rondas, reintentos y conflictos

1. Solo con UID verificado y app en primer plano: incorporar cola y perfil.
2. Descargar las cinco colecciones de ese UID, paginadas de 100 en 100.
3. Validar y aplicar lo descargado en una transacción, primero pacientes,
   tratamientos, dosis, alertas y preferencia. Un lote inválido revierte la
   importación; la ausencia de un documento no borra una fila local.
4. Enviar pendientes en orden de dependencias usando commits condicionales:
   `exists=false` para crear, `updateTime` exacto para modificar. El servidor
   exige revisión siguiente, propietario e identidad inmutables.
5. Confirmar la cola solo si corresponde a la mutación enviada. Si hubo otra
   edición durante el envío, se actualiza la base conocida y sigue pendiente.

Una respuesta perdida después del commit se reconoce por mutationId/contenido
al descargar: no se repite la creación. Una versión remota nueva ante una edición
local pendiente conserva ambos snapshots y bloquea ese registro hasta resolver.
No decide el reloj del celular ni hay sobrescritura silenciosa. Los demás
registros pueden avanzar si sus dependencias permiten el envío.

Una baja pendiente se rebasa sobre una edición remota nueva, salvo que cancele
un pendiente y el servidor ya tenga un resultado confirmado: se conserva el
resultado. Una baja remota impide resucitar el ID y conserva la edición local
como conflicto. La recuperación manual es explícita y documentada en la entrega
integrada. Room v3 distingue también el plan de generación en su índice; los
pendientes duplicados de una misma ocurrencia convergen sin borrar resultados.

Hay sondeo cada **60 segundos**, despertar por cambios/reintento y backoff de
5, 10, 20, 40, 60 segundos ante errores, limitado a primer plano. Recuperar red
retoma en el siguiente intento o al volver a primer plano. No hay listeners
Firestore, WorkManager, servicio, alarmas ni garantía de ejecución con la app
cerrada. La cola sobrevive a reiniciar el proceso y se retoma tras autenticar
la misma cuenta y abrir la app.

Esta primera implementación descarga snapshots completos paginados. Las lecturas
consumen la cuota Spark incluso sin cambios; no es aún un protocolo incremental
para grandes historiales. No activa Blaze ni propone ampliar facturación.
Una cuota agotada se expone como QUOTA y conserva pendientes.

## Bajas e historial

`deleteSyncedRecord` no usa DELETE remoto ni borra filas Room. Marca tombstones
durables. Una baja de paciente incluye tratamientos, dosis y alertas; una baja
de tratamiento incluye sus dosis. La cola local de la baja es atómica, aunque
los commits remotos individuales pueden completarse en rondas diferentes.
Los descendientes de un padre dado de baja se ocultan también por consulta,
evitando reapariciones durante una descarga o envío parcial.

**Desactivar** un tratamiento conserva los resultados e historial. La agenda
retira únicamente pendientes futuros generados, mediante tombstones. Los eventos
heredados y manuales se conservan.
Una baja explícita es otra operación, oculta esos registros y conserva las
filas físicas y las relaciones. Las reglas no permiten borrar físicamente
documentos ni pasar deleted de true a false. Administrar la base desde Console
debe respetar el mismo protocolo; borrar un documento manualmente no equivale
a una baja sincronizable.

## Credenciales, cachés y cierre

Se añade firebase-firestore **26.0.2** resuelto por BoM 34.7.0, sin KTX,
conservando Kotlin/Compose; se verifica con dependencyInsight.
Hilt configura el SDK con caché de memoria y obtiene el proyecto de su FirebaseApp.
Las operaciones de sincronización utilizan la [API REST oficial con ID token de Firebase Auth](https://firebase.google.com/docs/firestore/use-rest-api),
que aplica las mismas reglas de propietario. La cola/caché durable es únicamente
Room; no se encolan escrituras en el SDK global ligado a una Auth cambiante.

Cada transporte fija UID, ruta y FirebaseUser. Verifica identidad, correo
verificado y vigencia antes y después de renovar el token, y comprueba sub/UID
de sus claims. Cada petición fija su Authorization; no hay interceptor que tome
credenciales del usuario actual al despachar ni redirecciones/autenticador HTTP.
Los tokens no se guardan en Room, preferencias o logs. Un 401 permite un refresh
controlado del mismo FirebaseUser; no toma el FirebaseUser de otra cuenta.

Salir del UID revoca la sesión, cancela jobs y llamadas HTTP y retira observadores
de preferencias y Room. El cierre espera las transacciones antes de cerrar Room.
Una petición ya aceptada por el servidor podría completar con el token de A;
su respuesta tardía se descarta y nunca utiliza B. La siguiente apertura de A
reconcilia el resultado por la mutación durable. Cada UID tiene su propia base,
cola, snapshots y ciclo; no se usa una caché global de documentos o tareas.

## Reglas e índices: publicación

La ampliación de reglas de la versión integrada está **pendiente de publicar**.
El detalle exacto y el recorrido de Console están en [INTEGRATED_VERSION.md](INTEGRATED_VERSION.md).
Los resultados antiguos siguientes son históricos; los nuevos campos se validan
con Emulator Suite, sin afirmar un despliegue en producción.

Los archivos completos son [firestore.rules](firestore.rules) y
[firestore.indexes.json](firestore.indexes.json). El destino revisado mediante el
JSON local es dispensalud-130f5 / (default). La CLI informa **No authorized
accounts**, por lo que **no se han publicado reglas ni se han consultado datos
de producción**. Se conserva la configuración remota que el usuario describió
como denegar todo. Hasta publicar las reglas, la app mantiene la operación
local y reporta PERMISSION al sincronizar.

El cambio que se propone publicar reemplaza el denegar-todo por acceso exclusivo
al UID propietario con email_verified=true, solo a las cinco colecciones indicadas.
Valida campos exactos, tipos, rangos, horarios, referencias dentro del UID,
revisiones, timestamp del servidor e identidad inmutable. Deniega extras, IDs demo,
usuarios anónimos/no verificados, otros UID, hardware, rutas no previstas, borrado
físico y resurrección. La preferencia no interviene en la autorización.

Publicación manual en Firebase Console:

1. Abre [Firebase Console del proyecto](https://console.firebase.google.com/project/dispensalud-130f5/firestore).
   En Configuración del proyecto confirma **ID dispensalud-130f5**, no solo el nombre.
2. En Build → Firestore Database elige **(default)** → **Reglas**. Guarda una copia
   de las reglas existentes para poder volver a ellas.
3. Copia **todo** el contenido de firestore.rules del repositorio y reemplaza el
   editor. Revisa que solo se autoricen las rutas users/{uid}/... y que exista el
   cierre global denegar-todo. Pulsa **Publicar**.
4. No se requieren índices compuestos: se listan colecciones por ruta y nombre.
   firestore.indexes.json declara índices adicionales vacíos. No borres índices
   existentes ni actives servicios para esta entrega.
5. Actualiza el APK e inicia sesión con tus cuentas verificadas para la prueba
   real que se describe abajo. Publicar reglas no activa sincronización de la demo.

Si después se configura la CLI, verificar primero el proyecto y publicar únicamente
reglas: `npx firebase deploy --only firestore:rules --project dispensalud-130f5`.
No ejecutar despliegues generales de otros productos ni subir índices vacíos sobre
índices ajenos. No se usa Storage, Functions ni cuenta de servicio en el APK.

## Validación reproducible

```powershell
cd D:\dispensalud-codex
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
npm ci
$env:FIREBASE_EMULATORS_PATH = "$PWD\.firebase\emulators"
npm run test:sync
# El script ejecuta reglas y .\gradlew.bat testDebugUnitTest assembleDebug
# dentro de Emulator Suite, proyecto ficticio demo-dispensalud-sync, localhost:8088.
```

`npm run test:rules` ejecuta únicamente las reglas. La integración JVM con Emulator
Suite exige FIRESTORE_EMULATOR_HOST=127.0.0.1:puerto y usa tokens locales de prueba
solo en src/test; no hay autenticación simulada en la app. Sin ese entorno, esa
única prueba de integración se omite y las demás pruebas locales pueden ejecutarse
con `.\gradlew.bat testDebugUnitTest`. No se crean cuentas reales de prueba.

Resultados de la ejecución final:

| Comprobación | Resultado real |
|---|---|
| Reglas en Emulator Suite | **9 pruebas correctas**, 0 fallos: A, B, anónimo, no verificado, cinco colecciones, validación, 24 horarios, bajas, revisiones e historial |
| `.\gradlew.bat testDebugUnitTest` dentro de Emulator Suite | **125 pruebas**, 0 fallos, 0 errores, 0 omitidas |
| Integración Kotlin/Room → REST → Firestore Emulator | Incluida en las 125: dos dispositivos de A, B aislado, conflicto y resolución, bajas y lectura del servidor |
| Recuperación local | Cola offline al reabrir, commit con respuesta perdida, edición durante envío, incorporación repetible, pausa/reanudación y cancelación |
| Migración de esquema v1 real a v2 | Abre y valida Room, conserva paciente/tratamiento desactivado/dosis/marca; bootstrap idempotente |
| `assembleDebug` | **BUILD SUCCESSFUL**, APK generado |
| SDK resuelto | firebase-firestore 26.0.2, sin actualización de Kotlin/AGP |
| Fuera del alcance de edición | Diff vacío en ui/, recursos, tema y navegación |

Herramientas: Firebase CLI 14.26.0, Firestore Emulator 1.19.8, Node 24.22.0,
JDK de Android Studio. Las identidades sintéticas se utilizan exclusivamente
en pruebas locales/Emulator Suite. Los PERMISSION_DENIED de las pruebas negativas
son rechazos esperados, no acceso a producción. Se conservan los avisos de acceso
nativo de Robolectric/JDK; las comprobaciones concluyen correctamente.

Logs locales: `build/firestore-sync-validation.log`, `build/firestore-dependency.log`;
informe: `app/build/reports/tests/testDebugUnitTest/index.html`.
APK: `app/build/outputs/apk/debug/app-debug.apk`.
No se instaló este cambio en el celular del usuario ni se autenticaron cuentas
reales para validarlo. No se publicaron reglas, índices ni otros servicios.

## Archivos compartidos modificados

- `gradle/libs.versions.toml`, `app/build.gradle.kts`: Firestore/HTTP bajo versiones
  compatibles y MockWebServer para probar transporte.
- `DispensaludApplication.kt`: registro del ciclo de primer plano; conserva seeder.
- `data/account/AccountDataSession.kt`, `AccountDataSessionFactory.kt`: cola por
  sesión, migración, arranque/cancelación y contrato sync aditivo.
- `data/local/AppDatabase.kt`, `Daos.kt`, `di/DataModule.kt`: Room v2, migración
  aditiva y filtros de bajas. No se alteran las entidades clínicas ni relaciones.
- `data/auth/LocalProfilePreferences.kt`, `domain/auth/PresentationProfile.kt`,
  `viewmodel/AuthViewModel.kt`: observación/CAS del perfil por UID; firmas anteriores
  conservadas con implementaciones por defecto para contratos añadidos.
- `viewmodel/AccountWorkspaceViewModel.kt`: estados y acciones nuevos de sync,
  conservando state, retry, revoke y la factory de los cinco ViewModels existentes.
- `.gitignore`, `README.md`, `DATA_LAYER.md`, `LOCAL_ACCOUNTS.md`, `FIREBASE_AUTH.md`:
  exclusiones de herramientas y enlaces al alcance vigente.

Nuevos: `data/sync/`, `domain/sync/AccountSync.kt`, `di/SyncModule.kt`, esquema Room
`app/schemas/.../2.json`, cuatro archivos de pruebas JVM en `data/sync/`,
`firestore.rules`, `firestore.indexes.json`, `firebase.json`, `package.json` y lock,
`tests/firestore/ownership.test.mjs`, `tools/test_firestore.ps1` y este documento.
El esquema v1 y google-services.json permanecen intactos. No hay cambios en
`build.gradle.kts` raíz, AndroidManifest ni RepositoryModule. No se integra otra rama.

## Recorrido real pendiente con cuentas proporcionadas por el usuario

1. Publica las reglas revisadas. Instala el APK sin desinstalar ni borrar datos.
2. Con cuenta A verificada, abre pacientes/tratamientos existentes o crea un
   registro identificable de prueba. Mantén la app en primer plano y comprueba
   users/{UID de A}/patients y treatments en Console; la demo no debe aparecer.
3. En otro celular con la misma A, abre la app: debe descargar los registros.
   Cambia un dato, vuelve al primero y espera la siguiente ronda/reapertura.
4. Sin red, cambia datos; cierra/reabre y recupera conexión. La misma fila e ID
   deben confirmarse sin duplicados. La UI de esta rama todavía no dibuja el
   estado; usa Console y el contrato que integrará Antigravity.
5. Sal de A y entra a B: no deben aparecer datos, borradores o pendientes de A.
   Vuelve a A para comprobar conservación. Prueba la demo aparte y revisa que
   no aparezcan sus IDs en Firestore.
6. Edita la misma fila offline en dos equipos y conecta ambos. El contrato debe
   reportar conflicto y conservar ambas versiones. La resolución visual de
   conflictos queda para la integración de UI; no seleccionar automáticamente
   una versión desde una pantalla que todavía no implemente ese recorrido.
7. Para bajas, utiliza el contrato nuevo cuando se conecte su acción de UI;
   no borres documentos manualmente como sustituto del protocolo. Desactivar un
   tratamiento con el control existente debe conservar su historial.

Pendientes: publicación de reglas, prueba contra Firebase con cuentas del usuario,
integración visual de estados/conflictos y optimización incremental para grandes
historiales. No hay soporte de ejecución continua, hardware, IA ni archivos remotos.
