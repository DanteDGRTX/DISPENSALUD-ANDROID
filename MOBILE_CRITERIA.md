# Verificación actual de Programación en Móviles

Cierre del 26/11/2026 (Lima). Repositorio `D:/dispensalud-antigravity`, rama
`codex/verificacion-conjunta-20261126`, base inicial `b70741e`. Aplicación
`com.dante.dispensalud`, versión `1.3.1-care-summary`, código 5.

| Criterio | Estado y evidencia actual |
|---|---|
| Git | **Verificado localmente**. 40 commits al iniciar, 39 sin merges; historial descriptivo conservado. `.gitignore` excluye builds, APK y credenciales. Auditoría de blobs alcanzables y archivos sin secretos detectados; sin fechas o commits fabricados. |
| MVVM | **Verificado**. StateFlow con ciclo de vida, ViewModels, repositorios, coroutines, Hilt y fábricas por sesión; red fuera de Composables. Regresión de regreso al panel aprobada tras corregir selección de paciente. |
| IA | **Verificada con proveedor real**. Dos respuestas `gemini-3.5-flash-lite` desde el panel con oportunidades ficticias históricas en Firestore → Room. Registro manual cambia tomadas 0→1 y pendientes 2→1; fingerprints distintos. Error visible y reintento. |
| Datos | **Verificados**. Auth SDK real contra emulador, Room por UID, migraciones y sincronización. Alta web descargada y agenda móvil observada en web. 191 JVM/Robolectric + 13 de reglas, sin omisiones. |
| Servicios externos | **Gemini real; Firebase local verificado**. Django y dos JVM locales reales. Clave del proveedor solo en Django y ausente del APK. HTTPS productivo 200/401 comprobado sin sesión; acceso productivo autenticado pendiente. |
| UI/UX | **Verificada en Small_Phone**. Material 3, navegación, formularios, recreación, historial, alertas y perfiles. Diez casos del lote pasaron; demo corregida/repetida aprobada: once casos verificados. Dos fases conjuntas instrumentadas posteriores aprobadas. |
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
`D:/dispensalud-web/build/joint-verification/2026-11-26T13-21-56-564Z/`.
Contiene doce resultados `verified` en `results.json`, `android-sync.json`,
`android-device.json`, registros de instrumentación y capturas de agenda/IA/equipo.

- Paciente `7eb5b6b4-bfdf-4d38-902e-651a93fd1675`, tratamiento
  `ced3edff-a9b5-4dea-a0dd-7e2917dad9e7`, día `20783` (`2026-11-26`), Lima.
  Agenda `00:01,23:58`, `scheduleRevision=1`, observada en ambos clientes.
- B queda vacía y la sesión A revocada no puede escribir. Cuatro eventos de API,
  cuatro duplicados, cuatro conflictos 409; stock 5→4 una vez, sin alterar dosis.
- `build/joint-sync-regression.log`: 191 JVM/Robolectric y 13 de reglas aprobadas.
  `build/joint-offline-ui.log`: diez aprobadas y una falla del guion; el caso
  corregido aprobó en `build/joint-prototype-rerun.log`. Se conserva el intento.
- `build/joint-final-build.log`: construcción y lint, 0 errores/54 advertencias.
  Firma APK v2 verificada. Commits y hashes del cierre:
  `D:/dispensalud-web/build/joint-verification/final-verification.json`.

Room es la fuente local; la sincronización funciona con la app en primer plano.
Se preservan caché por UID, cola durable y bajas lógicas. Cerrar sesión revoca
repositorios y ViewModels. Fechas de seguimiento: Lima; instantes: epoch-millis
y UTC según contrato. ACCESS/SILENCED no acreditan ingesta. No hay motor,
medición de batería ni diagnóstico por IA.

Falta ensayo físico con Luis y recorrido autenticado con cuentas productivas de
prueba verificadas. El despliegue y las pruebas anteriores no sustituyen esos
ensayos. Jenkins sigue aplazado; la rúbrica final de Construcción y Pruebas debe
confirmarse aparte de los laboratorios encontrados. No se promete una nota.

APK de pruebas: `app/build/outputs/apk/debug/app-debug.apk`. Configuración y
comando conjunto: `README.md`. Contratos de recetas, fotos, Firestore y
`/api/devices/v1/` conservados.
