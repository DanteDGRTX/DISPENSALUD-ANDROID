# Verificación de Programación en Móviles

Auditoría iniciada el 25/11 y cerrada el 26/11/2026 (Lima), proyecto `D:/dispensalud-antigravity`, paquete
`com.dante.dispensalud`. Base `b6a7f6d`, rama `codex/android-proyecto-final-20261125`.
Los cambios locales anteriores del pastillero se conservaron; respaldo en
`build/mobile-audit/initial-worktree.patch` (ignorado). No se encontraron AGENTS.md aplicables.

| Criterio | Estado final | Evidencia | Corrección / aceptación |
|---|---|---|---|
| Git | Implementado y probado | Antes de esta tarea: 37 commits alcanzables, 36 sin merges, con descripciones reales; `.gitignore` excluye builds, APK, datos y credenciales | Se conserva el historial y se añaden commits de trabajo real. Auditoría de blobs e índice en `build/mobile-audit/git-audit.json`; sin hallazgos por patrones ni artefactos rastreados. No se simulan fechas ni desarrollo |
| MVVM | Implementado y probado | `AccountWorkspaceViewModel`, `CareSummaryViewModel`, `PrivatePhotoViewModel`, `DeviceViewModel`, repositorios, Hilt/fábricas y observación con ciclo de vida | Red y operaciones de fotos salen de Composables. Store por sesión sobrevive a recreación y se limpia al revocar; vistas envían acciones. Se evita reconstruir el panel por invalidaciones de Room sin cambios de pacientes |
| IA | Implementado y probado con proveedor real | `CareSummaryHttp`, `RemoteCareSummaryRepository`, `CareSummaryCard`, endpoint Django `/api/ai/v1/care-summary/` | Dos inferencias Gemini reales desde registros sintéticos persistidos en Room; al registrar una toma los contadores y fingerprint cambian. Caché hasta 5 min, mínimo 60 s, estados, reintento y cancelación. No se enviaron nombres, recetas, contactos ni IDs al modelo |
| Datos | Implementado y probado | Room por UID, migraciones 1→3/2→3, cola durable, contratos Firestore, HTTP asíncrono | 191 pruebas dentro de Emulator Suite, sin omisiones. Renovación 401 única, cancelación, respuestas tardías, aislamiento y persistencia. Room acredita la opción Room y/o Retrofit; Retrofit es una dependencia histórica, no se atribuye su uso al transporte actual OkHttp |
| Servicios externos | Gemini real probado; Firebase probado en emuladores en esta auditoría | SDK Auth/Firestore, fotos privadas y equipos, proveedor real desde backend | Alta/verificación/token/renovación/cierre con SDK contra Auth Emulator, persistencia y dos cuentas; inferencia real fuera del emulador. API oficial desplegada y HTTPS verificado. No se ejecutó una nueva sesión autenticada contra Firebase productivo |
| UI/UX | Implementado y probado | Material 3 personalizado, TopAppBar, barra inferior, FAB contextual, navegación, validación, estados y campos guardables | 11 pruebas instrumentadas sin conexión a Internet sobre Small_Phone; recreación real de Activity conserva borrador y edición persistida. Fotos/equipos esperan confirmación y evitan dobles acciones. Se conservó la identidad visual |
| Funcionamiento | Implementado y probado en software; montaje físico pendiente | Acceso, panel, pacientes, tratamientos, agenda, historial, alertas, perfil y equipo | Recorridos reales de Room y UI; creación del equipo, cuatro casillas, cuenta ajena 403, fotos subidas/borradas y archivo local conservado. Horas en Lima y observación desconocida explícita. ACCESS/SILENCED no confirman ingesta |

## Evidencia y límites

Pruebas ejecutadas tras las correcciones:

- `testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`: construcción
  y análisis correctos. Fuera de Emulator Suite: 190 aprobadas y una omitida.
- `npm run test:sync`: **13 pruebas de reglas + 191 JVM/Robolectric aprobadas**,
  cero fallos/errores/omisiones. Se registró el host del emulador como entrada de
  Gradle para impedir reutilizar una ejecución que omitió esa integración.
  La caché del emulador se separa de la de otros proyectos y se conserva PATH
  correctamente en Windows.
- Instrumentación sin Internet en `emulator-5560`: **11 aprobadas**. Incluye
  acceso/registro/recuperación sin enviar credenciales, borrador tras recreación,
  CRUD local, edición y reapertura, filtros, registro manual, alertas y estados.
- `tools/test_mobile_services.mjs --live-ai`: **3 instrumentadas aprobadas** con
  Django real local, SDK Firebase contra emuladores y modelo Gemini real. Dos
  inferencias separadas por el intervalo real: primero dos pendientes; después
  una toma registrada y una pendiente. También fotos mediante ViewModel y
  API de equipos con rechazo entre cuentas. Datos clínicos de prueba sintéticos.
- Backend completo: **268 aprobadas**, incluidos 116 casos Django y 21 recorridos
  de integración. No se presentan dobles JVM como pruebas externas.
- Lint: **0 errores y 54 advertencias** (actualizaciones de dependencias, recursos
  sin uso, KTX, iconos, EXIF y estilo). No se afirma cero advertencias.

La revisión encontró y corrigió reinicios transitorios del panel que cancelaban
IA, y asunciones antiguas de las pruebas sobre formularios restaurados, etiquetas
y dos botones válidos para limpiar filtros. Se mantuvieron las comprobaciones
de persistencia, aislamiento y navegación. El proveedor devolvió 503 durante
varios intentos: se probaron el error visible y un reintento interno acotado a
fallos transitorios; no se sustituyó por una respuesta fija.

Evidencia ignorada por Git: `build/mobile-audit/final-result.json`,
`services/result.json`, `sync-suite.log`, `offline-ui-tests.log` y
`public-api-result.json`; informes Gradle en `app/build/reports/`.

## APK y API oficial

APK debug 1.3, código 4, firma APK v2 verificada:
`D:/dispensalud-antigravity/app/build/outputs/apk/debug/app-debug.apk`.
SHA-256: `57ce9ed67f629f52e5399e88a2a0caaca45a88da77ae1012dde3d7531df4e986`.
Se comprobó el paquete y la ausencia de la clave privada real del proveedor y de
archivos administrativos dentro del APK. La configuración Firebase pública del
cliente cumple otra función y no es una credencial administrativa.

Backend: commit `b557731`, release activa `cps-ai-134f7b5d0fe6`, preparada y
activada con respaldo y validaciones Linux. Se conservaron la identidad privada
de Firestore y la configuración IA. HTTPS público: salud 200; equipos, fotos,
inventario, proxy Spring y POST de resumen sin token 401. Esto confirma rutas
y protección, no un recorrido autenticado productivo ni hardware físico.
Se ejecutó además una inferencia real directamente desde la nueva release AWS
con contadores sintéticos; `server-ai-result.json` confirma proveedor operativo
sin escribir datos clínicos. Esa comprobación no sustituye una sesión Android
autenticada contra el servidor oficial.

El Word actual describe cuatro casillas manuales, polling, eventos y API; no
acredita el montaje físico. No se controla un motor ni se muestra batería medida.
Las pruebas del ESP32 físico siguen dependiendo del circuito de Luis.

Pendientes: ensayo físico con Luis, nueva comprobación autenticada con la cuenta
del usuario en el servidor oficial, publicación/firma de distribución si se
solicita y revisión de advertencias de mantenimiento. No se promete una nota
ni se acredita estabilidad permanente, cuota ilimitada o funcionamiento del
montaje por haber compilado el APK. Jenkins permanece aplazado por el usuario.

Configuración mínima y comandos: `README.md`. Contratos existentes conservados:
`AI_PRESCRIPTION_CONTRACT.md`, `PRIVATE_PHOTOS.md`, reglas Firestore y API web.
