# Firebase: configuración y autenticación, etapa 1

> Actualización vigente: la integración de UI, sincronización y dosis está descrita en
> [INTEGRATED_VERSION.md](INTEGRATED_VERSION.md). Este documento conserva el contrato
> y la validación histórica de su etapa; sus pendientes de sincronización/generación
> y pantalla temporal fueron superados por la entrega integrada.

> La etapa 3 conecta datos mediante Firestore sin cambiar estas operaciones de
> identidad ni requerir Firestore para autenticar. Ver [FIRESTORE_SYNC.md](FIRESTORE_SYNC.md).

> Registro histórico de la etapa 1. La etapa 2, elegida por el usuario, ya habilita
> datos locales aislados por cuenta y sustituye la pantalla temporal por el panel
> propio de cada UID. No añade sincronización. Ver [LOCAL_ACCOUNTS.md](LOCAL_ACCOUNTS.md).

Implementado el 15 de noviembre de 2026 en `feature/antigravity-ui`, conservando el
historial, las pantallas de demostración y la barra inferior curva de Antigravity.
No se fusionó `master` ni se publicaron cambios en servicios remotos.

## Configuración local y dependencias

- `applicationId` y cliente Android del JSON: **`com.dante.dispensalud`**, comprobados.
- El archivo recibido se llamaba `app/google-services.json.json`. Se renombró a
  `app/google-services.json` conservando su contenido. Está excluido de Git.
  Para compilar en otro equipo, descargar el JSON de la misma aplicación Firebase
  y colocarlo en esa ruta con una sola extensión `.json`.
- Plugin Google Services **4.6.0**, Firebase BoM **34.7.0**, Auth **24.0.1** resuelto
  por la BoM y `kotlinx-coroutines-play-services` **1.10.2**, en el version catalog.
  Se utiliza el módulo principal `firebase-auth`, sin el antiguo módulo `-ktx`.
- Se conservan Kotlin/Compose 2.2.10, AGP, Gradle, SDK y dependencias de datos del
  proyecto. Auth 25.0.0 de la BoM 35.2.0 exigía metadatos Kotlin 2.4 y se descartó
  tras comprobar la incompatibilidad durante compilación. La BoM elegida compila
  con la configuración existente.
- Permiso `android.permission.INTERNET`. No requiere permiso interactivo del teléfono.
- Hilt proporciona `FirebaseAuth` con idioma español, el adaptador del SDK y el
  repositorio singleton. El SDK inicializa Firebase desde los recursos generados
  por Google Services y conserva/restaura la sesión.

Referencias oficiales consultadas:
[configuración Android](https://firebase.google.com/docs/android/setup),
[versiones y BoM](https://firebase.google.com/support/release-notes/android),
[correo y contraseña](https://firebase.google.com/docs/auth/android/password-auth),
[gestión y verificación de usuarios](https://firebase.google.com/docs/auth/android/manage-users).

## Flujo y límites

`AuthRepository` solo maneja identidad. `FirebaseAuthRepository` usa exclusivamente
el SDK real a través de `FirebaseAuthClient`; no hay autenticación alternativa de
demostración. `AuthViewModel` expone la sesión y la operación mediante `StateFlow`.

- Sin sesión: inicio de sesión, registro y recuperación; demostración opcional.
- Registro: nombre, correo, contraseña y confirmación. Se guarda el nombre como
  `displayName` de Firebase Auth y se envía la verificación. La contraseña conserva
  sus espacios; solo se normalizan los espacios exteriores del nombre/correo.
- Correo pendiente: reenviar, comprobar nuevamente y cerrar sesión. Comprobar usa
  `reload()` y `getIdToken(true)`; volver del navegador/correo también comprueba.
- Sesión verificada: **“Cuenta verificada; sincronización pendiente”**. Muestra solo
  el perfil de Auth y cierre de sesión. No abre repositorios ni pantallas de pacientes.
- Restauración: se consulta el servidor antes de aceptar una verificación almacenada.
  Si no hay conexión se ofrece reintentar o cerrar sesión. No se simula un acceso.
- Si falla el envío después de crear la cuenta, se conserva la sesión pendiente y
  se indica que la cuenta ya existe para permitir reenviar sin repetir el registro.
- Recuperación: respuesta neutra sobre la existencia del correo; el enlace se abre
  con el manejador web predeterminado de Firebase. No requiere Dynamic Links ni
  enlaces profundos de la app en esta etapa.
- Errores controlados en español para conexión, espera máxima de 25 segundos,
  credenciales, cuenta deshabilitada/revocada, correo en uso, contraseña débil,
  exceso de intentos y configuración. La cancelación normal se propaga.
- Los botones se deshabilitan durante operaciones y se ignoran dobles toques.

Los formularios siguen la referencia local de Stitch: marca, eslogan, tema oscuro,
tarjeta, selector de rol, campos con iconos y acciones de acceso/registro.
Todos los recursos e iconos se incluyen localmente. El selector de rol es solo
una preferencia visual: no se guarda como permiso, claim ni relación con usuarios.
Se conserva desplazamiento, ajuste al teclado, acciones Siguiente/Hecho,
etiquetas accesibles y anuncios de mensajes para lectores de pantalla.

Las contraseñas solo existen transitoriamente en memoria y en la solicitud al SDK.
No se guardan en `rememberSaveable`, Bundle, Room, preferencias ni logs propios;
se vacían al cambiar de formulario y al pasar al fondo. El SDK administra su sesión.

La demostración mantiene su base Room y el seeder anteriores, sin UID ni migraciones.
Su entrada es explícita desde la pantalla sin sesión, mantiene la etiqueta de
demostración y permite salir mediante el icono superior o el botón de bienvenida.
Nunca se asignan los fixtures ni las ediciones locales a una cuenta real.

No se añade SDK de Firestore, no se leen/escriben documentos ni se modifican reglas.
No se activa facturación, servicios de pago, hardware, IA ni sincronización.
Los límites y cuotas del plan Spark siguen siendo aplicables.

## Compilar y probar

En PowerShell desde `D:\dispensalud-antigravity`, con el SDK local y el JSON:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
# Con el emulador o celular conectado:
.\gradlew.bat connectedDebugAndroidTest
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.
Informe unitario: `app/build/reports/tests/testDebugUnitTest/index.html`.
Informe instrumentado: `app/build/reports/androidTests/connected/debug/index.html`.

Resultados reales del 15 de noviembre de 2026:

| Comprobación | Resultado |
|---|---|
| `testDebugUnitTest` | **84 pruebas**, 0 fallos, 0 errores, 0 omitidas |
| `assembleDebug` | **BUILD SUCCESSFUL**, APK debug generado |
| `connectedDebugAndroidTest` | **6 pruebas**, 0 fallos, 0 errores, 0 omitidas en Small_Phone, Android 17 / API 37 |
| Instalación y arranque | `adb install -r`: Success; `am start -W`: Status ok, arranque en frío |
| Revisión visual | Capturas de acceso, registro, recuperación y panel demo revisadas; se corrigió el contraste de títulos |

Las dos tareas solicitadas se ejecutaron individualmente y después se volvieron a
ejecutar juntas con las instrumentadas tras los últimos ajustes. La ejecución final
de las tres tareas terminó con **BUILD SUCCESSFUL**. El búfer de crashes de Android
consultado durante el arranque manual estaba vacío.

Las pruebas de autenticación unitarias usan un transporte/repositorio de prueba
exclusivamente bajo `src/test`: cubren restauración, recarga, separación de estados,
registro y envío parcial, reenvío, recuperación neutra, revocación, cierre, red,
timeout y cancelación; ViewModel cubre validaciones y dobles toques.
Las pruebas Compose comprueban la puerta por estado, selección de rol, acciones
y que la restauración del formulario descarta contraseñas.

`AuthEntryFlowTest` prueba la Activity y Hilt reales en Android, con validaciones
locales que impiden enviar solicitudes de registro o recuperación. El recorrido
instrumentado de demostración existente sigue probando Room y navegación.
Estas comprobaciones **no equivalen a probar un registro real contra Firebase**.
No se crean cuentas de Firebase, no se envían correos reales ni se utilizan cuentas
del usuario durante la validación automatizada.
No se probó registro, entrega de correo, acceso correcto ni recuperación contra el
backend real de Firebase, ni se probó en un celular físico. La prueba de sesión
verificada usa estados locales inyectados, nunca un inicio de sesión ficticio en la app.

## Prueba manual en tu celular

1. Copia e instala `app-debug.apk` y abre Dispensalud con Internet. Si actualizas
   una instalación con la misma firma, la demostración local se conserva.
2. Pulsa **¿No tienes cuenta? Crear cuenta**. Introduce tu nombre, un correo al que
   tengas acceso, contraseña y confirmación; pulsa **Registrarme**. Debe aparecer
   **Verifica tu correo**, sin pacientes. La contraseña debe cumplir la política
   configurada en el proyecto, además del mínimo local de seis caracteres.
3. Antes de verificar, puedes cerrar sesión y entrar con ese correo y contraseña:
   debes volver a la pantalla pendiente. Pulsa **Reenviar verificación** si lo
   necesitas; evita envíos repetidos para no alcanzar las cuotas.
4. Abre el correo de Firebase y su enlace. Revisa spam. Vuelve a la app y pulsa
   **Ya verifiqué mi correo**. Debe mostrar **Cuenta verificada; sincronización
   pendiente**, tu nombre/correo y ningún paciente de demostración.
5. Cierra la app completamente y vuelve a abrirla con Internet: debe restaurar
   esa sesión. Pulsa **Cerrar sesión**; vuelve al acceso. Atrás no debe recuperar
   una pantalla autenticada. Puedes cerrar sesión también sin conexión.
6. En **¿Olvidaste tu contraseña?**, introduce el mismo correo y pulsa **Enviar
   enlace**. Abre el enlace recibido, elige una contraseña nueva y vuelve para
   iniciar sesión con ella. El correo tiene que existir para recibir el mensaje,
   aunque la respuesta de la app es deliberadamente neutra.
7. Para comprobar errores, intenta acceder con contraseña incorrecta y después
   sin Internet. Debe mostrar un error y permitir reintentar, sin crear una sesión.
   Desde el acceso, **Modo demostración** → **Entrar en modo demostración** abre
   los datos ficticios anteriores; usa **Salir de demostración** para volver.

## Configuración pendiente

No se necesita Firestore ni facturación para este alcance. Según el contexto
proporcionado, correo/contraseña ya está habilitado. Falta validar en el proyecto
real, con una cuenta elegida por el usuario, la entrega de verificación/recuperación,
la actualización del estado y la restauración/cierre reales.
Si los correos no llegan, revisar spam, plantillas, proveedor habilitado y cuotas
en Firebase Console; revisar restricciones de la clave de cliente si aparece
un error de configuración. No se alteró la consola desde este trabajo.
El aislamiento y sincronización por usuario requieren una etapa posterior antes
de habilitar pacientes para una sesión autenticada.
