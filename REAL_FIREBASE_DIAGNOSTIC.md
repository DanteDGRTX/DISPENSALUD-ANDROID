# Diagnóstico real de Firestore y avisos de interfaz

Fecha: 16 de noviembre de 2026, contexto America/Lima.
Carpeta: `D:\dispensalud-codex`, rama `feature/codex-data`.

## Alcance y procedencia del APK

Al iniciar se comprobaron ambos paquetes instalados mediante SHA-256 del base.apk,
comparándolo con `app/build/outputs/apk/debug/app-debug.apk` de este checkout.

```text
1000f9112e87ddccf6c10723050035395168c195e4aff92ef04b38bf14cfcb8e
```

| Emulador | Resultado |
|---|---|
| Small_Phone, emulator-5554 | Coincidía con ese APK al iniciar la revisión; se reabrió con sus datos, sin reinstalar ni borrar |
| Pixel_10_Pro_XL, emulator-5556 | Coincidía con ese APK; se ejecutaron las pruebas reales y quedó abierto con la cuenta verificada |

Procedencia del APK: rama feature/codex-data, implementación `47960ee` y entrega
`f1ca41e`, incluyendo `3925546`. Android instala un APK, no una rama Git; la
identificación se hizo por igualdad binaria con el artefacto de esa entrega.
Los cambios de este diagnóstico son pruebas y documentación: no cambian el APK
de producción, las pantallas, recursos, tema o navegación.

**El usuario limitó después el trabajo a Pixel_10_Pro_XL.** No se inspeccionó la
sesión de Small_Phone después de esa indicación. Por tanto, no se afirma que
ambos emuladores usen el mismo UID ni cuentas distintas. La comparación de UID,
el intercambio entre dos emuladores y el aislamiento entre dos cuentas reales
quedan pendientes por ese alcance. No se descargaron imágenes de Android.

## Sesión real y protección de datos

Pixel estaba inicialmente sin sesión. Un intento de acceso fue rechazado y el
usuario completó después el acceso manualmente. Se verificaron FirebaseAuth real,
correo verificado y correspondencia con AccountDataSession antes de consultar
o modificar registros. Las distintas aperturas de Pixel conservaron la misma
huella SHA-256 de UID. No se registran aquí correo, contraseña, token ni UID en claro.

Las pruebas utilizan los repositorios, el motor y el transporte REST de la app,
con FirebaseSyncTokens y el proyecto real **dispensalud-130f5 / (default)**.
No usan Emulator Suite, autenticación ficticia, cuentas nuevas ni una base demo.
La edición desde el lado remoto también se ejecutó desde el diagnóstico en Pixel
con el token del propietario; **no sustituye una prueba en un segundo dispositivo**.

Se conservó el paciente y tratamiento existentes. El tratamiento original estaba
en revisión 2 y siguió en revisión 2 después de todas las pruebas. Las copias
locales comparadas de los datos originales se conservaron sin cambios.

## Resultados completados

| Prueba real | Resultado |
|---|---|
| Restauración de sesión y descarga inicial | SYNCED, sin error, 0 pendientes, 0 conflictos; 1 paciente y 1 tratamiento existentes descargados |
| Lectura directa del servidor | Paciente original revisión 1, tratamiento original revisión 2; IDs iguales a las filas locales |
| Creación de fixture por repositorios reales | Se añade un paciente ficticio y un tratamiento inactivo de prueba; servidor confirma revisión 1 |
| Pixel → Firestore | Edición local del tratamiento ficticio confirmada en revisión 2 |
| Firestore → Pixel | Commit remoto condicional sobre el mismo fixture, revisión 3; el motor descarga y aplica el contenido nuevo en Room |
| Edición sin conexión | Se deshabilitan temporalmente Wi-Fi y datos del Pixel; una lectura real falla, la edición local queda con 1 pendiente y error CONNECTION |
| Recuperación de internet | Se restauran las conexiones; se confirma exactamente una revisión nueva, 3 → 4; SYNCED, 0 pendientes y 0 conflictos |
| Cierre y reapertura | Force-stop y apertura sin borrar datos; misma cuenta, contenido y revisión 4 conservados |
| Duplicados y conservación | Un único paciente/ tratamiento del fixture en local y servidor; los registros originales permanecen |
| Comprobación visual | La lista muestra el paciente ficticio y su tratamiento con la última edición; el aviso estático sigue apareciendo incluso con SYNCED |

Se conservan, sin borrarlos, estos registros ficticios claramente identificados:

```text
Paciente: PRUEBA SYNC Pixel 16NOV
ID: real-sync-20261116-01
Tratamiento: PRUEBA SYNC - sin medicamento real
ID: real-sync-20261116-01-treatment
Estado del tratamiento: inactivo
```

Su campo de dosis contiene un texto de prueba que identifica la edición realizada
sin conexión; ese texto es contenido del fixture, no el estado del motor. No es
una indicación clínica, una toma registrada ni una conexión al dispensador.

## Avisos de sincronización: diagnóstico confirmado

El problema es la integración visual pendiente, no un error actual de sync en
las rondas verificadas. Los siguientes textos son literales y no leen syncState:

- `ui/DispensaludApp.kt`: cabecera CUENTA · DATOS LOCALES.
- `ui/screens/DashboardScreen.kt`: datos guardados solo en este teléfono / sincronización pendiente.
- `ui/screens/AuthScreens.kt`: sincronización con otros dispositivos pendiente.
- `ui/screens/AboutScreen.kt`: sincronización pendiente.

La evidencia `baseline-confirmed.json` y su captura corresponden a una cuenta
verificada con SYNCED, sin error ni cola, mientras la pantalla aún muestra esos
literales. No se ocultaron ni reemplazaron por un mensaje siempre positivo.

Antigravity debe enlazar el `AccountWorkspaceViewModel.syncState` existente a la
UI de la sesión actual, manteniendo demo separada y el reinicio al cambiar UID:

| Estado real | Presentación que debe contemplar la integración |
|---|---|
| SYNCED | Última ronda completa confirmada; fecha informativa de lastSuccessMillis |
| SYNCING | Ronda en curso, conservando visibles los datos de Room |
| PENDING | Cantidad de cambios pendientes; no afirmar envío confirmado |
| ERROR | Distinguir conexión, autenticación, permisos, cuota, conflictos y datos/almacenamiento |
| INACTIVE | Motor pausado o sin sesión; no afirmar sincronización continua |

La UI debe tratar también pendingCount, conflictCount y error, y conectar syncNow
como reintento. Los conflictos requieren mostrar ambas versiones y una decisión
explícita. Cambiar un literal por “Sincronizado” sin ese enlace sería incorrecto.
El contrato completo ya está en FIRESTORE_SYNC.md. Esta entrega respeta que
Antigravity siga trabajando: no modifica UI ni integra su rama.

## Pendiente de eventos de dosis: otra funcionalidad

Se observaron **0 eventos de dosis activos** en la cuenta. El texto del panel
aparece cuando no hay una próxima dosis registrada. La sincronización replica
eventos existentes, pero no genera eventos a partir de los horarios.

Recorrido actual confirmado en código:

1. `TreatmentViewModel.createTreatment` construye Treatment y llama a treatments.create.
2. `RoomTreatmentRepository.create` inserta únicamente un tratamiento.
3. La sesión encola ese tratamiento para Firestore; no llama a DoseRepository.create.
4. `DashboardViewModel` consulta DoseRepository y selecciona eventos PENDING
   futuros de tratamientos activos. No calcula una agenda nueva desde Treatment.
5. Los eventos aparecen por creación explícita del repositorio, importación de
   eventos remotos o seeder de demostración; este último no se usa en cuentas reales.

Falta un generador de agenda idempotente y su política de cambios. Antes de
ampliar el alcance deben definirse:

- Horizonte finito para tratamientos sin fecha final y reposición de días futuros.
- Zona America/Lima y límites de fecha/hora para horarios y cambios de día.
- Identidad determinista por tratamiento/instante para no duplicar eventos entre
  equipos, reinicios o generación offline; el índice único local no sustituye la
  identidad remota compartida.
- Qué hacer con eventos futuros PENDING al editar horarios, fechas o desactivar;
  conservar eventos e historial ya registrados sin inventar tomas u omisiones.
- Cuándo ejecutar el generador: app abierta y, solo si se acuerda, trabajo periódico
  separado. Generar una agenda no implica notificaciones, dispensación ni hardware.

Se necesitarían pruebas de reinicio, concurrencia entre equipos, fechas límite,
edición de pautas e historial. No se implementó generación, notificaciones,
hardware o IA en este diagnóstico; el aviso no se retiró.

## Pruebas, incidencias y artefactos

Se completaron **7 ejecuciones instrumentadas reales correctas**: autenticación
ya iniciada, baseline confirmado, fixture, actualización local, actualización
remota, recuperación offline y reapertura. `assembleDebugAndroidTest` y
`assembleDebug` concluyen correctamente. El APK principal conserva su SHA-256.
Las 125 pruebas JVM/9 de reglas documentadas en la entrega previa son validación
local histórica; no se presentan como pruebas reales nuevas contra Firebase.

Incidencias diferenciadas:

- Primer diagnóstico bloqueado por falta de sesión en Pixel; luego resuelto por
  acceso completado por el usuario. No fue un fallo de descarga Firestore.
- Un sondeo inicial capturó el estado transitorio SYNCING y falló su aserción.
  Se corrigió la herramienta de diagnóstico para esperar SYNCED o ERROR; no se
  alteró el motor para maquillar el resultado.
- CONNECTION durante el corte de red fue el fallo esperado; se recuperó con
  cola vacía y revisión única al restablecer internet.
- Los avisos estáticos continúan sin enlazar el estado y requieren integración
  de UI. La generación automática de dosis sigue siendo una etapa pendiente.

Los informes y capturas, con datos de la cuenta, quedan **solo en el build local**,
excluidos de Git: `build/real-sync-validation/`.

```text
pixel-authenticated.json
baseline-confirmed.json / .png
fixture-created.json / .png
pixel-to-firestore.json
firestore-to-pixel.json / .png
offline-recovered.json / .png
after-restart.json / .png
final-checks.json
*-run.txt
final-build.log
```

`RealSyncProbeTest` está en src/androidTest. Se omite sin realSyncProbe=true;
los modos que modifican datos exigen un fixture con prefijo real-sync y huella
de cuenta esperada. No acepta credenciales ni autentica cuentas. Sus consultas
y mutaciones están fijadas a la sesión verificada, y solo modifica sus fixtures.
No se ejecutó el resto del runner sobre la cuenta del usuario.

No se cambiaron reglas, índices publicados, facturación o servicios. No se borró
ni desinstaló ninguna app, cuenta o registro. No se hizo merge de Antigravity.
