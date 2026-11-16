# Etapa 2: datos locales separados por cuenta

> Actualización vigente: la integración de UI, sincronización y dosis está descrita en
> [INTEGRATED_VERSION.md](INTEGRATED_VERSION.md). Este documento conserva el contrato
> y la validación histórica de su etapa; sus pendientes de sincronización/generación
> y pantalla temporal fueron superados por la entrega integrada.

> Registro histórico. La etapa 3 añade sincronización con Firestore manteniendo
> las bases por UID y la demostración separada. Consulta [FIRESTORE_SYNC.md](FIRESTORE_SYNC.md)
> para Room v2, cola, bajas, estados compatibles de UI y reglas pendientes de publicar.

Alcance elegido por el usuario el 15 de noviembre de 2026: aislamiento local por
cuenta, **sin sincronización con Firestore**. Se conserva `feature/antigravity-ui`,
el historial y la barra curva. No se fusiona `master`.

## Comportamiento

Una cuenta con correo verificado entra ahora a un panel propio, inicialmente vacío,
con la barra existente de Inicio, Pacientes, Historial y Alertas. Puede registrar
pacientes, crear/editar tratamientos y consultar sus registros locales.
La cabecera indica **CUENTA · DATOS LOCALES**. El panel informa que los datos están
solo en este teléfono y que la sincronización está pendiente. **Mi cuenta** muestra
el perfil de Firebase y permite cerrar sesión; también hay cierre en la barra superior.

Los registros permanecen al cerrar y volver a abrir la cuenta con el mismo UID en
este teléfono. Otra cuenta empieza vacía. No se trasladan fixtures ni ediciones
hechas en demostración. La demostración conserva `dispensalud.db`, el seeder y sus
funciones anteriores, con entrada explícita desde la pantalla sin sesión.

Los formularios, selección de paciente, filtros, navegación y ViewModels se descartan
al abandonar una sesión. Al entrar con otra cuenta, Atrás no recupera sus pantallas
ni borradores. Volver a la misma cuenta abre una nueva sesión local con los registros
persistidos y formularios nuevos.

El selector Familiar/Cuidador/Enfermera continúa siendo una preferencia visual y no
concede permisos sobre pacientes de otras cuentas.

## Persistencia y acceso

- Una base Room por UID, llamada `account-<SHA-256 del UID completo>.db`. El UID no
  se usa como ruta y el nombre no contiene el correo. Es determinista y distingue
  mayúsculas. La demostración no usa este espacio de nombres.
- Se conserva **Room v1** y su esquema exportado. No hay migración destructiva,
  copias de la base de demostración, borrado de tablas ni cambios en los fixtures.
- `AccountDataSessionFactory`, proporcionada por Hilt, verifica el UID autenticado
  antes y después de abrir Room en IO. Solo admite `AuthSession.Verified`.
- `AccountDataSession` fija sus cinco repositorios a esa base; no consulta una
  base global cambiante para atender una operación pendiente.
- Cada sesión observa Auth y se revoca al salir de su UID verificado. La revocación
  no se deshace al volver a entrar con el mismo UID. Las lecturas dejan de emitir
  registros y las operaciones rechazadas devuelven `ACCESS_DENIED`.
- Cada escritura comprueba el acceso antes de entrar y antes de terminar su
  transacción. Un cambio detectado durante la operación revierte sus cambios.
  El cierre de Room espera la finalización de la operación en curso y ocurre en IO.
- `AccountWorkspaceViewModel` abre/cierra las sesiones al cambiar Auth, maneja
  carga/error/reintento y no utiliza datos demo como respaldo de un error.
- Cada sesión tiene un `ViewModelStore` y un identificador de navegación propios.
  Un `ViewModelProvider.Factory` crea los cinco ViewModels con repositorios fijos
  a esa sesión; Hilt conserva la provisión de Auth, el coordinador y la demostración.
  El store se limpia al salir de la interfaz de cuenta.
- Una respuesta tardía de apertura para otro UID no puede renderizar sus datos:
  la interfaz comprueba identidad y vigencia antes de montar la navegación.

No se añade cifrado de SQLite en esta etapa: este es aislamiento de acceso dentro
de la aplicación. Firebase sigue administrando la identidad y sus tokens; no se
guardan contraseñas. No se imprimen UID, correos ni registros de pacientes en logs propios.

Se reutilizan [las transacciones de Room](https://developer.android.com/reference/kotlin/androidx/room/package-summary)
y [las factories de ViewModel](https://developer.android.com/topic/libraries/architecture/viewmodel/viewmodel-factories).

## Funciones que siguen pendientes

No se añaden dependencias de Firestore, reglas, lecturas, escrituras remotas,
servicios de pago ni facturación. No hay sincronización entre celulares ni copia
de los registros en Firebase. Cerrar sesión conserva los registros locales; borrar
los datos de la aplicación elimina esa persistencia local.

La autenticación/restauración sigue verificándose con Firebase como en la etapa 1;
no se sustituye por un acceso offline ficticio. Una vez abierta, las operaciones
de pacientes y tratamientos usan Room y no Firestore.

En cuentas reales no aparece el estado de dispositivo ni el botón de sincronización
de demostración. La fuente remota de los repositorios de cuenta devuelve un error
de función pendiente, sin simular batería, conexión ni dispensación.
No se generan dosis automáticamente, ni se implementan hardware, notificaciones,
escaneo de recetas o IA. Esos límites siguen vigentes.

## Validación y prueba manual

Las pruebas nuevas usan dos UID locales inyectados **solo en `src/test`**, con Room
real. No crean cuentas ni sustituyen el repositorio Firebase en la aplicación.
Cubren los cinco repositorios, persistencia al reabrir, revocación permanente,
retirada de datos observables, transacciones interrumpidas, conservación de demo,
ausencia de hardware ficticio, coordinación de Auth y descarte de navegación/borradores.

En Windows los nombres de los métodos de prueba son cortos para que las rutas
temporales de Robolectric y SQLite no excedan el límite de rutas del entorno.
Las capturas locales de Compose se dibujan con Canvas, como en las pruebas
existentes de la barra, para evitar la espera de PixelCopy bajo Robolectric.

Comandos de compilación:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleDebugAndroidTest
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.
Informe unitario: `app/build/reports/tests/testDebugUnitTest/index.html`.
Captura local: `app/build/account-validation/account-home.png`.

Resultados reales del 15 de noviembre de 2026:

| Comprobación | Resultado |
|---|---|
| `testDebugUnitTest` | **99 pruebas**, 0 fallos, 0 errores, 0 omitidas |
| `assembleDebug` | **BUILD SUCCESSFUL**, APK debug generado |
| `assembleDebugAndroidTest` | APK de pruebas generado |
| Runner Android en `emulator-5556` | **OK (6 tests)**, sin fallos |
| Actualización en `Small_Phone` (`emulator-5554`) | `adb install -r`: Success, sin borrar datos |
| Arranque de la versión actualizada | `am start -W`: Status ok; pantalla de acceso abierta |
| Búfer de crash consultado | Vacío durante la comprobación de arranque |

Las 15 pruebas adicionales corresponden a 10 de persistencia/acceso, 2 del
coordinador de sesión y 3 de interfaz/navegación. El aislamiento entre identidades
se prueba localmente con UID inyectados. No se probó un intercambio entre dos
cuentas reales de Firebase ni se crearon cuentas para esta entrega.

El resultado del runner queda en `app/build/account-validation/instrumented-run.txt`.
La ejecución usó los APK compilados y el comando:

```powershell
& 'C:\Users\Admin\AppData\Local\Android\Sdk\platform-tools\adb.exe' -s emulator-5556 shell am instrument -w -r com.dante.dispensalud.test/androidx.test.runner.AndroidJUnitRunner
```

Las pruebas instrumentadas se ejecutan en un AVD separado y recién creado, para
no borrar la sesión de la cuenta usada por el usuario en `Small_Phone`. Se instalan
el APK y el APK de pruebas y se invoca el runner explícitamente sobre ese dispositivo.
No se ejecuta `connectedDebugAndroidTest` sobre todos los dispositivos conectados.

Para comprobarlo con tus cuentas:

1. Actualiza instalando el nuevo APK sobre la versión anterior con la misma firma;
   no desinstales ni borres los datos de la app.
2. Entra con tu cuenta A verificada. Debe aparecer el panel vacío, sin Juan Pérez
   ni otros fixtures de demostración. En Pacientes registra un nombre que puedas
   reconocer como de prueba y, si deseas, un tratamiento manual.
3. Cierra y reabre la app: deben conservarse esos registros y la cuenta A.
4. Cierra sesión. Entra con otra cuenta B verificada que tú elijas: debe empezar
   vacía y no mostrar pacientes, tratamientos, historial ni borradores de A.
5. Registra un dato distinto en B. Cierra sesión y vuelve a A: deben aparecer solo
   los registros originales de A. Atrás no debe recuperar pantallas de B.
6. Cierra sesión y entra a Modo demostración: debe conservar el prototipo anterior
   sin los pacientes privados de A ni B. Sal de demostración antes de volver al acceso.

No se crean cuentas reales para estas pruebas desde Codex. La confirmación anterior
del usuario de que el acceso funciona no equivale a una prueba de dos cuentas con
este nuevo aislamiento; el recorrido manual anterior queda disponible para validarlo.
