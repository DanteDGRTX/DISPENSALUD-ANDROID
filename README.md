# Dispensalud Android

Prototipo académico Android para el seguimiento de pacientes, tratamientos y eventos de dosis de un dispensador de medicamentos.
Interfaz en español con Jetpack Compose y Material 3 en modo oscuro.

**El dispositivo y los datos iniciales son de demostración.** La aplicación incluye autenticación real con
Firebase por correo/contraseña. Cada cuenta verificada tiene pacientes y tratamientos locales propios;
la demostración permanece separada. La sincronización sigue pendiente. No conecta con hardware ni dispensa medicamentos.

## Descargar e instalar

El APK del prototipo se distribuye en [Releases](https://github.com/DanteDGRTX/DISPENSALUD-ANDROID/releases).

1. Descarga el archivo `.apk` en un celular con Android 7.0 o superior (API 24).
2. Ábrelo desde Archivos y permite la instalación desde esa fuente si Android lo solicita.
3. Instala Dispensalud. Puedes crear/iniciar sesión o elegir **Modo demostración** → **Entrar en modo demostración**.

La primera etapa de Firebase se entrega en el APK compilado localmente; las releases anteriores
pueden corresponder al prototipo. Ver [configuración y prueba de acceso](FIREBASE_AUTH.md).

## Funciones

- **Cuenta:** registro, verificación y reenvío, acceso, recuperación, restauración y cierre de sesión con Firebase Auth.
- Las cuentas verificadas acceden a sus datos **locales y separados por UID**. La demostración conserva datos ficticios independientes.
- **Inicio:** selección de paciente, próxima dosis existente, dosis del día, alertas y estado local del dispensador demo.
- **Pacientes:** lista, búsqueda, registro manual, contacto de emergencia y foto local opcional con iniciales de respaldo.
- **Tratamientos:** consulta, creación y edición de medicamento, dosis, horarios, compartimento, fechas y estado activo.
- **Historial:** filtros por paciente, fechas y estado; adherencia calculada a partir de los eventos registrados.
- **Alertas:** filtros de lectura y marcado como leídas.
- Estados de carga, éxito, vacío y error; reintentos y formularios desplazables con validaciones.

## Arquitectura

| Capa | Tecnologías |
|---|---|
| Interfaz | Kotlin, Jetpack Compose, Material 3, Navigation Compose |
| Estado | AuthViewModel, AccountWorkspaceViewModel y cinco ViewModel por sesión, StateFlow, `collectAsStateWithLifecycle()` |
| Identidad | Firebase Authentication, correo/contraseña y verificación de correo |
| Persistencia | Room, repositorios y modelos de dominio validados |
| Inyección | Hilt y KSP |
| Concurrencia | Kotlin coroutines y Flow |
| Pruebas | JUnit, Robolectric y pruebas instrumentadas de Compose |

Package: `com.dante.dispensalud`. Zona de negocio: `America/Lima`.
La rama predeterminada es `feature/antigravity-ui`; contiene la integración completa del prototipo y el historial de desarrollo.

## Abrir y compilar

```sh
git clone https://github.com/DanteDGRTX/DISPENSALUD-ANDROID.git
cd DISPENSALUD-ANDROID
```

Abre el proyecto en Android Studio, configura el SDK de Android con API 37 y sincroniza Gradle.
Usa el JDK de Android Studio para iniciar el wrapper; el proyecto declara Java 25 para el daemon de Gradle mediante sus toolchains.
La ubicación del SDK se configura localmente desde Android Studio o en un `local.properties` propio.
Coloca el archivo local `google-services.json` de la aplicación Firebase `com.dante.dispensalud`
en `app/`. Está excluido de Git. Ver [FIREBASE_AUTH.md](FIREBASE_AUTH.md).

En PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

Con un emulador o celular conectado:

```powershell
.\gradlew.bat connectedDebugAndroidTest
```

El APK generado está en `app/build/outputs/apk/debug/app-debug.apk`.
Los resultados de pruebas están en `app/build/reports/`.

## Validación del prototipo

Validación real del 16 de noviembre en Pixel_10_Pro_XL: descarga, envío,
edición remota, recuperación offline sin duplicados y reapertura correctos.
Los avisos estáticos de UI y la generación de dosis siguen pendientes.
Ver [REAL_FIREBASE_DIAGNOSTIC.md](REAL_FIREBASE_DIAGNOSTIC.md).

Etapa Firestore en `feature/codex-data`: **125 pruebas JVM/locales**, **9 de reglas**
en Emulator Suite y APK debug compilado. Reglas pendientes de publicación, sin
pruebas contra producción ni cambios de UI. Ver [FIRESTORE_SYNC.md](FIRESTORE_SYNC.md).

Presentación y perfiles actualizados: **105 pruebas unitarias**, **9 instrumentadas**
y compilación debug correctas. Se repiten las tres pruebas visuales afectadas,
también a 320 dp con fuente al 200 %. El APK quedó instalado y abierto en Small_Phone
sin borrar sus datos. Ver [PRESENTATION_PROFILES.md](design/PRESENTATION_PROFILES.md).

Etapa de aislamiento local validada el 15 de noviembre de 2026: **99 pruebas
unitarias**, **6 instrumentadas** en un emulador separado y APK debug compilado.
La versión actualizada quedó abierta en Small_Phone mediante instalación sin borrado.
Ver [LOCAL_ACCOUNTS.md](LOCAL_ACCOUNTS.md) para resultados y prueba con dos cuentas.

Etapa Firebase validada el 15 de noviembre de 2026: **84 pruebas unitarias**, **6
instrumentadas** en Small_Phone API 37 y compilación debug correctas. No se crearon
cuentas reales. Detalle y límites en [FIREBASE_AUTH.md](FIREBASE_AUTH.md).

Validación realizada el 13 de noviembre de 2026:

- 50 pruebas unitarias aprobadas, sin fallos ni errores.
- Compilación debug correcta.
- 5 pruebas instrumentadas aprobadas en el emulador Small_Phone, API 37.
- Instalación y arranque en frío comprobados; capturas de los flujos principales revisadas.

No se ha probado con un dispensador real ni en un celular físico.
Los registros ficticios creados durante las pruebas de interfaz no se empaquetan en el APK.

## Alcance pendiente

Conexión al hardware, dispensación, generación automática de eventos futuros desde los tratamientos,
notificaciones, planificación en segundo plano, escaneo/OCR de recetas, integración real de IA y servicios remotos.
Crear o editar un tratamiento conserva los eventos históricos y no genera nuevas dosis automáticamente.

## Documentación

- [Sincronización Firestore: contrato de UI, cola, reglas y publicación](FIRESTORE_SYNC.md)
- [Presentación y selector Usuario / Cuidador](design/PRESENTATION_PROFILES.md)
- [Logos y PillBox Pro originales: recursos locales y pantallas](design/BRAND_ASSETS.md)
- [Datos locales separados por cuenta, sin sincronización](LOCAL_ACCOUNTS.md)
- [Firebase Auth: configuración, pruebas y recorrido en celular](FIREBASE_AUTH.md)
- [Contrato de datos y ViewModel](DATA_LAYER.md)
- [Entrega, pruebas, instalación y recorrido de presentación](PROTOTYPE.md)
- [Referencia visual de Stitch](design/README.md)

El repositorio conserva el código y su historial. Las credenciales, `local.properties`, bases locales,
archivos de compilación y APK no se guardan en Git; el APK se adjunta como artefacto de una release.
