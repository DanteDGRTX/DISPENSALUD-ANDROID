# Actualización de hardware - 24/11/2026

ESP32 DevKit V1, batería de litio y cuatro casillas con retiro manual, sin motor.
Se añadió Mi pastillero: crear/vincular, invitaciones, horarios, stock estimado,
reposición, última conexión y actividad separada de las tomas manuales.
Nuevas entradas limitadas a casillas 1..4. El contrato histórico 1..28 conserva
lectura y datos existentes. No se mide porcentaje de batería.

La red del equipo usa DeviceRepository/DeviceHttp; el ViewModel gestiona estado,
y Compose presenta formularios. Se conservan Room, Firebase, fotos y la IA.
Versión APK 1.2-four-slots, versionCode 3. Build/lint aprobados; 164 casos,
163 aprobados y uno omitido. Sin emulador/dispositivo Android disponible para
pruebas instrumentadas nuevas. Falta activar API oficial y probar el ESP32 real.

El usuario autorizó estos cambios en esta conversación. El informe académico
queda para después. El historial de versiones siguiente se conserva.

# Primera versión integrada sin hardware · 16 noviembre 2026

> Actualización al guardar `prototipo-funcional-v1`: el usuario confirmó que las
> pruebas manuales entre dispositivos y cuentas terminaron correctamente. Los
> rechazos y pendientes descritos abajo documentan el momento de la entrega
> inicial; no describen un fallo actual verificado. Esta publicación conserva
> esa evidencia, no repite las pruebas manuales ni modifica las reglas desplegadas.
> El [README](README.md) recoge el alcance y la validación vigentes.

## Integración y alcance

Trabajo en `D:\dispensalud-codex`, rama `feature/codex-data`. Ambas ramas estaban
limpias al comenzar: Codex `8a09bb4`, Antigravity `c5556e3`. Merge normal
`e8b0c7e`, sin conflictos y sin incorporar master. Se conservan los informes
anteriores, incluidos `REAL_FIREBASE_DIAGNOSTIC.md` y los artefactos ignorados de
las pruebas reales. No se editó el otro worktree.

Se mantienen los logos, recursos locales, selector Usuario/Cuidador, barra curva,
autenticación real y bases por UID. La demostración sigue en su base independiente;
ni su seeder ni sus datos se exportan a Firebase. No se conectan hardware, IA,
alarmas, Storage, Functions, Blaze ni facturación.

## Contratos y pantallas

- `AccountWorkspaceViewModel.syncState` alimenta `AccountSyncPanel` y los componentes
  de Antigravity. Se muestran sincronización, número de pendientes, errores,
  reintento, pausa y conflictos. **Sincronizado** exige `SYNCED`, cero pendientes,
  cero conflictos y una ronda confirmada (`lastSuccessMillis`). Internet no decide
  ese estado. Pulsar la insignia abre el detalle; **Actualizar** solicita una ronda.
- **Revisar** consulta conflictos tipados y presenta las dos versiones. Las
  acciones llaman a `resolveSyncConflict`, con `syncOperationState` para envío y
  errores. `KEEP_LOCAL` rebasa también la versión de agenda del tratamiento;
  `USE_REMOTE` es una elección explícita. No se puede resucitar una baja remota.
  Un resultado manual generado que compite con una baja se conserva como conflicto
  y permite `RECOVER_MANUAL`: copia explícita con ID estable `manual-<hash>` y
  procedencia manual, sin revivir el documento cancelado. Se rechaza si sus padres
  están dados de baja o si ya existe una ocurrencia manual/heredada incompatible.
- `PatientsViewModel.updatePatient(Patient)` usa `PatientRepository.update`.
  **Pacientes → paciente → Editar paciente** abre el formulario preparado por
  Antigravity. Conserva ID y relaciones; la cuenta proviene de la sesión, nunca de
  un campo editable. Valida, bloquea dobles envíos y devuelve errores locales.
- `DoseRepository.recordManual(id, takenAt, omitted=false)` es aditivo. La interfaz
  incluye un valor por defecto de fallo para implementaciones antiguas; producción
  usa Room con la protección de `AccountDataSession`. No hay autenticación ficticia.
- `DoseActionsViewModel.recordTaken/recordOmitted`, con `operationState`, sirve al
  panel y al historial. Cada destino obtiene repositorios de su sesión fija.
- `DashboardData.dosisDebidasDelDia` añade el denominador diario sin romper las
  firmas anteriores. Inicio muestra próxima dosis, eventos del día y progreso;
  Historial mantiene filtros y añade gráfico de adherencia y registro manual.

Las pantallas afectadas son Inicio, detalle/edición de paciente, edición de
tratamiento, Historial, Mi cuenta y Acerca de. La cabecera común refleja el estado
real en todas las rutas de cuenta. Se mantiene **Sin dispositivo vinculado**.

## Agenda y generación

`DoseGenerationPolicy(days=7)` se proporciona por Hilt; acepta 1–30 días.
`Clock` es inyectable y la zona de negocio es explícitamente **America/Lima**.
El horizonte es `[ahora, ahora en Lima + days días)`. Se respetan fecha inicial y
final inclusivas y los horarios HH:mm. No se rellena pasado ni se inventa una toma
u omisión cuando llega o vence una hora.

Se ejecuta en la misma transacción Room al crear/editar tratamientos y durante
cada ronda con la app abierta, antes de descargar y después de aplicar la descarga
completa. Al abrir la app se extiende de nuevo; offline se generan y se encolan
localmente aunque falle la red. El motor comprueba cada 60 segundos en primer
plano y utiliza reintentos de 5–60 segundos. No hay ejecución continua garantizada
con la app cerrada, WorkManager ni notificaciones.

Identidad determinista, versión `v1`:

```text
planKey = SHA256(v1|treatmentId|patientId|scheduleRevision|startEpochDay|endEpochDay-o-vacío|activo|horarios-ordenados)
doseId  = dose- + SHA256(v1|treatmentId|scheduledEpochMillis|planKey)
```

`scheduleRevision` comienza en 0 y solo aumenta al cambiar fechas, horarios o
actividad. Corregir medicamento/dosis conserva IDs. Los horarios que siguen
siendo válidos conservan sus eventos anteriores, incluso al cambiar otra hora.
La generación repetida y dos instalaciones con el mismo plan producen los mismos
IDs; las escrituras remotas usan las precondiciones y revisiones existentes.

Solo se dan de baja **pendientes futuros generados** que dejan de pertenecer al
plan. Se conservan físicamente con su metadata. `retiredByPlanKey` indica qué
agenda los retiró y evita que una baja explícita reaparezca al extender esa misma
agenda. Una nueva agenda puede reprogramar una ocurrencia cancelada con otro ID;
el tombstone anterior permanece. Los tombstones antiguos sin esta metadata se
respetan de forma conservadora. Si dos planes recibidos generan un mismo horario,
se conserva determinísticamente un pendiente y se retiran los duplicados futuros;
la consulta también evita duplicar pendientes de una ocurrencia ya existente.
No se eliminan resultados manuales, eventos heredados ni historial vencido al
editar o desactivar. Las dosis de un tratamiento con conflicto esperan su resolución
antes de enviarse. Un resultado confirmado remoto prevalece sobre una cancelación
local de un pendiente que todavía no se había confirmado en el servidor.

## Registro manual y métricas

Las acciones aparecen en dosis **pendientes cuyo horario ya llegó**. El diálogo
exige confirmación; cancelar no escribe. Una toma requiere fecha AAAA-MM-DD y hora
HH:mm en Lima y no admite futuro. La validación vuelve a ejecutarse en el repositorio
dentro de la transacción: el registro debe seguir pendiente, no estar dado de baja,
pertenecer a esta base/cuenta y no tener otro resultado para esa ocurrencia.

- `TAKEN`: hora real menor o igual al horario programado.
- `LATE`: hora real estrictamente posterior, sin inventar un margen clínico.
- `MISSED`: omisión confirmada explícitamente; sin hora de toma.
- `recordSource=MANUAL`, `recordedAt`: procedencia y momento de confirmación.

Se muestra **Registro manual**. Una acción no acredita dispensación, retiro de
pastillas ni ingestión verificada por un equipo. Los resultados confirmados no
se convierten de nuevo en pendientes por el paso del tiempo.

Progreso diario y adherencia: `(TAKEN + LATE) / dosis cuyo horario <= ahora` en
Lima, por paciente y rango de fechas. El historial muestra pendientes vencidas
por separado de omisiones explícitas. Las futuras no forman parte del denominador;
con denominador cero no se muestra un porcentaje inventado. El filtro de estado
cambia la lista, manteniendo el cálculo por paciente/fechas. No es evaluación clínica.

## Room y compatibilidad

Room continúa como fuente de lectura y cola durable por UID. La migración
`MIGRATION_2_3` añade `scheduleRevision`, `origin`, `planKey`, `recordSource`,
`recordedAt`, `retiredByPlanKey`, y cambia el índice único de dosis a
`(treatmentId, fechaHoraProgramada, planKey)` para retener cancelaciones anteriores.
No reconstruye ni borra tablas. Se conserva `MIGRATION_1_2` y se exporta `3.json`.
Los registros antiguos reciben origen `LEGACY`, agenda vacía y metadata manual nula.
Se prueban migraciones desde v1 y v2, incluida cola pendiente y conflicto preexistente.

El formato remoto conserva `schemaVersion=1` y admite campos opcionales. Para
registros antiguos sin cambios, el codec omite los valores nuevos por defecto,
evitando falsas ediciones durante la incorporación inicial. Se conservan IDs y
versiones; no se reimportan datos de demostración. **Actualiza ambos dispositivos**:
el APK anterior tenía un codec estricto y no entiende los campos nuevos.

## Reglas pendientes de publicación

Proyecto comprobado: **dispensalud-130f5**, base **(default)**, paquete
**com.dante.dispensalud**. Esta entrega no publicó reglas. La CLI no tiene una
cuenta autorizada (`firebase login:list --json`); no se extrajeron credenciales del
navegador. Las pruebas siguientes usan un proyecto demo local y no acreditan que
las reglas nuevas estén publicadas en producción.

Cambios exactos en `firestore.rules`:

1. `treatments.body.scheduleRevision` opcional, entero 0–999999999. En actualizaciones
   debe mantenerse si no cambió la agenda o crecer en uno si cambió.
2. `doseEvents.body` admite el grupo completo `origin`, `planKey`, `recordSource`,
   `recordedAt`, con tipos/enums y coherencia. Se admite además `retiredByPlanKey`
   como hash de 64 caracteres, solo en bajas de pendientes generados.
3. El ID generado se valida con SHA-256 de tratamiento, instante y planKey. No
   cambian propietario, paciente, tratamiento, instante ni identidad de agenda
   de una dosis. Una confirmación manual valida fecha y hora sin futuro y un
   resultado no vuelve a pendiente ni pierde su procedencia manual.
4. Continúan correo verificado + UID propietario, rutas cerradas, validación de
   padres, CAS/revisión, prohibición de borrado físico y de resucitar tombstones.

`firestore.indexes.json` no cambia: no se requieren índices compuestos nuevos.
No publiques una configuración vacía encima de índices personalizados existentes.

Para publicar desde Console:

1. Abre `https://console.firebase.google.com/project/dispensalud-130f5/firestore/databases/-default-/rules`.
2. Comprueba en el selector **dispensalud-130f5**, **Firestore Database → (default)
   → Reglas**. Guarda una copia de las reglas vigentes para revisión.
3. Copia **todo** `D:\dispensalud-codex\firestore.rules`, revisa los cambios arriba
   descritos y pulsa **Publicar**. No cambies las pestañas de datos/índices ni otros productos.
4. Abre el APK actualizado y pulsa **Actualizar**. Si las reglas antiguas rechazan
   los campos, la UI debe mostrar error y conservar pendientes; no se borra la cola.

Alternativa, después de iniciar sesión en la CLI y verificar el proyecto:
`firebase deploy --project dispensalud-130f5 --only firestore:rules`.

## Prueba manual de la entrega

APK: `D:\dispensalud-codex\app\build\outputs\apk\debug\app-debug.apk`.
Instalar como actualización, sin desinstalar ni borrar almacenamiento.

1. Abre con la cuenta verificada existente. Comprueba estado real en la cabecera;
   pulsa la insignia para detalle y **Actualizar** para una ronda.
2. Edita un paciente y comprueba sus tratamientos. Crear uno activo con un horario
   próximo debe generar las oportunidades futuras en Inicio/Historial sin historial pasado.
3. Cuando llegue la hora, abre **Registrar toma**, revisa fecha/hora y confirma.
   Prueba también cancelar, una fecha futura rechazada y una **Registrar omisión**
   explícita en otra oportunidad. Comprueba procedencia y métricas.
4. Cambia un horario o desactiva: resultados anteriores y horarios no afectados
   permanecen; solo se cancelan pendientes futuros afectados.
5. Con las reglas publicadas y el mismo APK/cuenta en otro dispositivo, pulsa
   **Actualizar** en ambos y compara cambios. Repite una edición offline, vuelve a
   conectar y comprueba pendientes cero, ausencia de duplicados y reapertura.
6. Para probar aislamiento real con otra cuenta, introduce tú sus credenciales;
   no se han creado cuentas reales nuevas en esta entrega.

La prueba real anterior de Firebase queda en `REAL_FIREBASE_DIAGNOSTIC.md` y no
se presenta como prueba de producción de estos nuevos campos. La validación nueva
de red/reglas se realiza con Emulator Suite; la prueba de interfaz de Pixel usa
Room en memoria y datos ficticios que no se suben a Firebase.

## Resultados ejecutados de esta entrega

| Validación | Resultado |
|---|---|
| Merge normal de Antigravity | `e8b0c7e`, sin conflictos; conserva `3925546` y `c5556e3` |
| `npm run test:sync` | Emulator Suite local, proyecto `demo-dispensalud-sync`, 13 pruebas de reglas correctas |
| `testDebugUnitTest` dentro de Suite | **146 pruebas, cero fallos/errores/omitidas** |
| Integración REST con Firestore Emulator | Dos bases/instalaciones independientes: IDs generados, resultados manuales en ambos sentidos, conflicto de horarios y resolución, aislamiento, bajas |
| Migraciones | 1→3 y 2→3 con pacientes, tratamientos, dosis y metadata de cola/conflicto conservadas |
| Reinicio offline | Generación y cola durables; recuperación y acuse sin repetir escrituras |
| `assembleDebug` / `assembleDebugAndroidTest` | **BUILD SUCCESSFUL** |
| Pixel_10_Pro_XL, `emulator-5556` | **5 pruebas instrumentadas correctas**: recorrido integrado con Room en memoria y cuatro de componentes de estado/operaciones/fotos |
| Reapertura normal de la app instalada | Sesión y datos existentes conservados; nueva cabecera y dosis futuras visibles; sin desinstalar ni borrar almacenamiento |
| Firestore de producción tras abrir | UI muestra rechazo de permisos y **7 cambios pendientes**. Las reglas ampliadas no están publicadas; no se afirma sincronización real exitosa de dosis nuevas |

Las primeras pasadas detectaron ajustes en las expectativas de migración/cabecera,
la conversión hexadecimal de las reglas y el manejo de hilo/desplazamiento del
test instrumentado. Se corrigieron y se repitieron hasta los resultados anteriores.
No se usó la prueba real optativa para crear cuentas ni nuevos fixtures remotos.
Small_Phone y su instalación permanecen sin intervención en esta entrega.

Evidencia local ignorada por Git:
`build/integration-emulator-suite.log`, `build/integration-pixel-tests.log`,
`build/integration-android-build.log` y `app/build/reports/tests/testDebugUnitTest/`.
El SHA-256 del APK instalado en Pixel coincide con el artefacto conjunto:
`2d850f7902aabe5f2836fc88135a02ceb9656faaaeb2c43ea49670eff5b1b59d`
(27 806 324 bytes). Esta huella corresponde a los cambios de código, no incluye
los archivos de documentación ni los APK en Git.

## Archivos compartidos modificados después del merge

- Datos: `data/account/AccountDataSession.kt`, `AccountDataSessionFactory.kt`;
  `data/local/AppDatabase.kt`, `Entities.kt`, `Daos.kt`; `data/mapper/Mappers.kt`;
  `data/repository/RoomRepositories.kt` y nuevo `DosePlanner.kt`.
- Sincronización: `data/sync/SyncJournal.kt`, `SyncCodec.kt`, `AccountSyncController.kt`.
- Dominio/Hilt: `domain/model/Models.kt`, `ScreenData.kt`, nuevo
  `DoseScheduleIdentity.kt`; `domain/repository/Repositories.kt`,
  `domain/sync/AccountSync.kt`, `di/DataModule.kt`.
- ViewModel: `PatientsViewModel.kt`, `DashboardViewModel.kt`,
  `AccountWorkspaceViewModel.kt` y nuevo `DoseActionsViewModel.kt`.
- UI: `ui/AccountWorkspace.kt`, `DispensaludApp.kt`,
  `components/StateViews.kt`, nuevo `AccountSyncPanel.kt`;
  `screens/AboutScreen.kt`, `AuthScreens.kt`, `DashboardScreen.kt`,
  `FormScreens.kt`, `HistoryScreen.kt`, `ScreenComponents.kt`,
  `TreatmentsScreen.kt` y nuevo `ManualDoseDialog.kt`.
- Persistencia/servidor: esquema Room `app/schemas/.../3.json`, `firestore.rules`.
  No se modificaron índices, dependencias Gradle ni recursos después del merge.
- Pruebas: `DosePlanningTest`, `FirestoreEmulatorTest`, `SyncEngineTest`,
  `SyncMigrationTest`, `AccountDataSessionTest`, `DashboardViewModelTest`,
  `AccountWorkspaceTest`, `RealSyncPresentationTest`, `IntegratedAccountFlowTest`
  y `tests/firestore/ownership.test.mjs`.
- Documentación: este informe, `README.md`, `FIRESTORE_SYNC.md`, y notas de
  actualización en `DATA_LAYER.md`, `LOCAL_ACCOUNTS.md`, `FIREBASE_AUTH.md`.
