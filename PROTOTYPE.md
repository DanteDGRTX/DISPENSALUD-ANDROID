# Dispensalud: prototipo Android para presentación

Entrega del 13 de noviembre de 2026 en `feature/antigravity-ui`, package `com.dante.dispensalud`.
Se conservaron los avances sin commit de Antigravity, sus componentes y tema, y la capa de datos existente.
No se hizo merge con `master`. La referencia de Stitch está descrita en [design/README.md](design/README.md).

## Funciones disponibles

- Entrada explícita en modo demostración, con carga, error y reintento de la inicialización local.
- Tema oscuro Material 3, tarjetas de 20 dp y navegación inferior Inicio, Pacientes, Historial y Alertas.
- Inicio conectado a `DashboardViewModel`: selección de paciente, próxima dosis existente, eventos del día,
  alertas recientes, batería y stock guardados. Sincronización identificada como eco local de demostración.
- Lista y búsqueda de pacientes, alta validada con `PatientsViewModel`, foto local opcional e iniciales.
- Detalle del paciente; consulta, alta y edición de tratamientos con `TreatmentViewModel`, horarios,
  compartimento, fechas y estado activo. Editar conserva la identidad del tratamiento y su historial.
- Historial con `HistoryViewModel`: filtros por paciente, fechas inclusivas y estado; adherencia calculada
  por el ViewModel con sus oportunidades vencidas. Sin denominador se muestra un mensaje, no un 0% inventado.
- Alertas con `AlertsViewModel`: selección de paciente, filtros de lectura y marcado como leídas en Room.
- Estados Loading, Success, Empty y Error con reintento; errores de escritura separados de las listas.
- Formularios desplazables que reservan espacio al teclado, validan antes de guardar y evitan doble envío.
- `MainActivity` usa `@AndroidEntryPoint`; los ViewModel se obtienen con Hilt por destino de navegación.
  Los StateFlow de pantalla y operaciones se recogen con `collectAsStateWithLifecycle()`.

Las dependencias estaban correctamente ubicadas en `dependencies`; se conservaron KSP, Hilt, Room y desugaring.
Se corrigieron recursos de texto ausentes y un icono no disponible en el avance anterior.
`rememberUriBitmap` está definido y probado: decodifica imágenes locales en IO, limita su tamaño,
reacciona al cambio de URI y permite mostrar iniciales ante archivos ausentes o inválidos.

## Validación ejecutada

JDK local de Android Studio: `C:\Program Files\Android\Android Studio\jbr`.

| Comprobación | Resultado real |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | BUILD SUCCESSFUL; 50 pruebas, 0 fallos, 0 errores, 0 omitidas |
| `.\gradlew.bat assembleDebug` | BUILD SUCCESSFUL; APK debug generado |
| `.\gradlew.bat connectedDebugAndroidTest` | BUILD SUCCESSFUL; 5 pruebas, 0 fallos, emulador Small_Phone, API 37 |
| Instalación con `adb install -r` | Success |
| Repetición directa de `PrototypeFlowTest` con instrumentación | OK (1 test) |
| Arranque en frío con `am start -W` | Status: ok, LaunchState: COLD |
| Logcat AndroidRuntime/Dispensalud tras el arranque | Sin errores observados en la ventana consultada |

Las pruebas de interfaz recorren el modo demo, validación y alta de un paciente, creación y edición de
un tratamiento, recreación de la Activity, fechas inválidas y filtro vacío del historial, limpieza de filtros,
lectura de una alerta y vuelta a Inicio. También verifican los cuatro estados, reintento,
resultado de una escritura rápida y carga/fallo de fotos locales. Se revisaron visualmente capturas de
Inicio, Tratamientos, Historial y Alertas.

Espresso se actualizó de 3.5.1 a 3.7.0 para resolver el fallo de `InputManager.getInstance` de la herramienta
de pruebas en el emulador actual. Referencia: [notas oficiales de AndroidX Test](https://developer.android.com/jetpack/androidx/releases/test).

Informes locales (excluidos de Git):

- `app/build/reports/tests/testDebugUnitTest/index.html`
- `app/build/reports/androidTests/connected/debug/index.html`
- Capturas revisadas: `app/build/ui-validation/{home,treatments,history,alerts}.png`

No se probó en un celular físico ni con un dispensador real.

## APK e instalación

Ruta exacta: `D:\dispensalud-antigravity\app\build\outputs\apk\debug\app-debug.apk`.
Tamaño: 20 566 312 bytes. Es un APK debug firmado para pruebas, compatible desde Android 7.0 (API 24).
SHA-256: `f401314bf73445c595a71c5d55b1cd2bec664607afddf2ecf47a9408432b2d8a`.

1. Copia `app-debug.apk` al celular por USB o tu medio de transferencia habitual.
2. Ábrelo desde Archivos y permite temporalmente instalar aplicaciones desde esa fuente si Android lo solicita.
3. Pulsa Instalar, abre Dispensalud y selecciona **Entrar en modo demostración**.

También puedes instalarlo por USB con depuración USB activada y el dispositivo autorizado:

```powershell
& 'C:\Users\Admin\AppData\Local\Android\Sdk\platform-tools\adb.exe' -d install -r 'D:\dispensalud-antigravity\app\build\outputs\apk\debug\app-debug.apk'
```

## Recorrido sugerido para presentar

1. Entrar en modo demostración y explicar que los valores del dispositivo provienen de datos locales de ejemplo.
2. En Pacientes, abrir Juan Pérez para consultar su tratamiento, o crear un paciente ficticio.
3. Agregar un tratamiento manual, guardar, abrir Editar tratamiento y comprobar el cambio.
4. Abrir Historial, mostrar sus eventos y aplicar un filtro de fecha o estado.
5. Abrir Alertas, marcar una como leída y usar el filtro Leídas.

## Pendiente

Conexión a hardware, dispensación real, generación automática de eventos futuros a partir de tratamientos,
notificaciones y planificación en segundo plano, escaneo/OCR de recetas, integración real de IA,
autenticación y sincronización remota de pacientes. No se incorporó autenticación ficticia ni IA simulada.
Las ediciones de tratamientos no generan dosis nuevas; el panel solo propone eventos futuros que ya existen.
Los datos de demostración no se reinician por fecha ni al reabrir la app.

`local.properties`, credenciales, bases locales, APK y salidas de build no están versionados.
Las pruebas de UI usan pacientes ficticios y una alerta de prueba; esos registros no se empaquetan en el APK.
