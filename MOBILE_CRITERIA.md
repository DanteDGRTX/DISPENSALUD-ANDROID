# Verificación actual de Programación en Móviles

Cierre del 26/11/2026 (Lima). Repositorio `D:/dispensalud-antigravity`, rama
`codex/auditoria-cuatro-cursos-20261126`, base inicial de esta auditoría `11bc91b`,
corrección de conteo de pruebas `b4cab5c`. La auditoría previa partió de `b70741e`.
Aplicación
`com.dante.dispensalud`, versión `1.3.1-care-summary`, código 5.

| Criterio | Estado y evidencia actual |
|---|---|
| Git | **Verificado localmente**. 42 commits en `b4cab5c`, 41 sin merges; historial descriptivo conservado. `.gitignore` excluye builds, APK y credenciales. Auditoría de 458 blobs alcanzables por patrones y valor privado conocido, sin hallazgos; sin fechas o commits fabricados. El análisis no prueba ausencia de cualquier secreto posible. |
| MVVM | **Verificado**. StateFlow con ciclo de vida, ViewModels, repositorios, coroutines, Hilt y fábricas por sesión; red fuera de Composables. Regresión de regreso al panel aprobada tras corregir selección de paciente. |
| IA | **Verificada con proveedor real**. Dos respuestas `gemini-3.5-flash-lite` desde el panel con oportunidades ficticias históricas en Firestore → Room. Registro manual cambia tomadas 0→1 y pendientes 2→1; fingerprints distintos. Error visible y reintento. |
| Datos | **Verificados**. Auth SDK real contra emulador, Room por UID, migraciones y sincronización. Alta web descargada y agenda móvil observada en web. 191 JVM/Robolectric + 13 de reglas, sin omisiones. |
| Servicios externos | **Gemini real; Firebase local verificado**. Django y dos JVM locales reales. Clave del proveedor solo en Django y ausente del APK. HTTPS productivo 200/401 comprobado sin sesión; acceso productivo autenticado pendiente. |
| UI/UX | **Verificada en Small_Phone en el alcance ejecutado**. Material 3, navegación, formularios, recreación, historial, alertas y perfiles. Lote previo de la misma versión: diez casos aprobados y uno fallido del guion, corregido y repetido con éxito. En esta auditoría: dos fases conjuntas instrumentadas aprobadas; no se presentan los once casos anteriores como una suite nueva. |
| Funcionamiento | **Verificado en software/API**. Login, permisos, paciente/tratamiento web → Room, agenda móvil → web, dos cuentas aisladas, cuatro casillas y errores visibles. ESP32 representado por cliente de prueba de API; montaje pendiente. |

## Corrección y alcance

Al volver a Inicio, un efecto resolvía el primer paciente y otro enviaba `null`
al resumen, dejando el botón sin paciente. Ahora `DashboardData.patient` decide
la selección. `IntegratedAccountFlowTest` verifica generación/reintento al
navegar y volver con Room y un fallo controlado de repositorio: es una regresión,
no una inferencia. `JointProductFlowTest` comprueba además el proveedor real.

La demo instrumentada confundía el texto aún editándose con una fila persistida;
su espera ahora exige la fila antes de recrear Activity. Se repitió y aprobó.

La fábrica admite explícitamente Firestore Emulator solo en debug, proyecto
`demo-dispensalud-web`, loopback 8089; rechaza otros destinos. Hilt normal sigue
fijado a producción. El APK mantiene la API oficial HTTPS en el flujo de usuario.

## Evidencia actual

Ejecución conjunta aprobada:
`D:/dispensalud-web/build/joint-verification/2026-11-26T22-13-40-587Z/`.
Contiene doce resultados `verified` en `results.json`, `android-sync.json`,
`android-device.json`, registros de instrumentación y capturas de agenda/IA/equipo.

- Paciente `26020f7e-57c2-47ff-b8de-d777dd69921e`, tratamiento
  `888445c7-8805-4870-96d8-b072103eee69`, día `20783` (`2026-11-26`), Lima.
  Agenda `00:01,23:58`, `scheduleRevision=1`, observada en ambos clientes.
- B queda vacía y la sesión A revocada no puede escribir. Cuatro eventos de API,
  cuatro duplicados, cuatro conflictos 409; stock 5→4 una vez, sin alterar dosis.
- `build/audit-four-courses/sync.log`: 191 JVM/Robolectric y 13 de reglas aprobadas
  en ejecución fresca. `services/result.json`: dos casos equipo/fotos, cero omitidos.
  El runner sin `--live-ai` selecciona solo esos dos casos; no cuenta una inferencia
  omitida como aprobada. La IA real se comprobó por separado en el flujo conjunto.
  `build/joint-offline-ui.log`: diez aprobadas y una falla del guion; el caso
  corregido aprobó en `build/joint-prototype-rerun.log`. Se conserva el intento.
- `build/audit-four-courses/android-build.log`: construcción y lint, 0 errores/54 advertencias.
  Firma APK v2 verificada. Commits y hashes del cierre:
  `D:/dispensalud-web/build/audit-four-courses/final-audit.json`.
  SHA256 APK: `31fa16b3072d8ea82a3aa706f23d4932d5f306c87c7def3cb767f9549f02f5f4`.

Room es la fuente local; la sincronización funciona con la app en primer plano.
Se preservan caché por UID, cola durable y bajas lógicas. Cerrar sesión revoca
repositorios y ViewModels. Fechas de seguimiento: Lima; instantes: epoch-millis
y UTC según contrato. ACCESS/SILENCED no acreditan ingesta. No hay motor,
medición de batería ni diagnóstico por IA.

Falta ensayo físico con Luis y recorrido autenticado con cuentas productivas de
prueba verificadas. El despliegue y las pruebas anteriores no sustituyen esos
ensayos. Por ello el cierre móvil global es **PARCIAL**: su comportamiento aislado
está verificado, pero falta el recorrido Firebase productivo autenticado. La matriz
integral web `docs/CUMPLIMIENTO.md` contiene 244 filas para los cuatro cursos y
sus evidencias; no traslada resultados históricos al código actual. Jenkins sigue
aplazado; los criterios explícitos de Construcción y Pruebas se contrastan con los
laboratorios disponibles, sin certificar una rúbrica final no suministrada.

El origen Android tiene `master=49e7234` y PR3 abierto en `b6a7f6d`, con cero
revisiones registradas al consultar GitHub. El código local auditado aún no está
publicado allí. No se hicieron push, merge o cambios de protección en este cierre.

APK de pruebas: `app/build/outputs/apk/debug/app-debug.apk`. Configuración y
comando conjunto: `README.md`. Contratos de recetas, fotos, Firestore y
`/api/devices/v1/` conservados.
