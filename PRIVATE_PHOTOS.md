# Fotos privadas compartidas — contrato v1 y validación local

Base Android inspeccionada en lectura: `f719117`; web base `25247ab`.
Servidor/web implementado primero en commit
`3239f500b19ab39a94d037fab4b85729ae04886a` de `D:\dispensalud-web`.
No se modificaron reglas Firestore, Firebase Storage, Blaze, AWS ni AgroSmart.

## Causa y separación de campos

Perfil de cuenta: AuthUser solo contenía UID/nombre/correo/verificación, sin foto;
los dibujos Usuario/Cuidador son recursos estáticos. Paciente: Patient.foto/Room
guarda una URI local de OpenDocument y conserva el permiso; SyncCodec exporta
siempre foto:null. El avatar anterior solo aceptaba URI locales. No había subida
ni una foto remota que compartir; web también exige foto:null.

Se conservan Room, su esquema y `Patient.foto`, incluidas URI antiguas. No se
copian esas URI a Firestore ni se borran archivos antiguos. El editor conserva la
previsualización y ofrece «Subir foto local / reintentar» solo por acción explícita.
Para pacientes nuevos, guardar primero y esperar a que Firestore confirme el
paciente antes de compartir. Quitar referencia local no borra la foto compartida.
«Eliminar foto compartida» elimina únicamente la versión del servidor/caché nueva.

## Contrato común

Contrato completo previo a los clientes en web:
`docs/FOTOS_PRIVADAS_CONTRATO.md`, incluido también en el paquete de despliegue.
Índice privado Django, distinto para `profile` y `patient:<id>`; referencia
`private-photo:v1:<id generado por servidor>`. No se añade un campo a Firestore.

- GET `/api/photos/v1/`: índice de referencias propio.
- GET/PUT/DELETE `/api/photos/v1/profile/` o `patients/<id>/`.
- GET `/api/photos/v1/files/<id>/`: bytes JPEG tras autorizar por token y paciente.
- Authorization Bearer solo en cabecera, sin cookies, redirecciones o HTTP cache.
- PUT binario, Content-Type JPEG, If-Match e Idempotency-Key. DELETE con If-Match.
  Conflicto 409 exige actualizar referencia; no se sobreescribe sin revisión.
- Servidor valida firma/cuenta Firebase y propiedad Firestore con el token del
  usuario. Almacenamiento privado shared, nunca alias público ni URLs con tokens.
- Input JPEG/PNG/WebP <=2 MiB, <=4096 por dimensión y <=4.194.304 píxeles; salida
  JPEG <=512, <=128 KiB, sin EXIF. Cuotas 8 MiB/UID, 64 fotos/UID y 128 MiB total.

Android decodifica muestreando, corrige orientación y comprime la selección a JPEG
<=512 antes de enviar; sube bytes, no la URI. Se mantienen mensajes de envío,
error/reintento y selección. La carga autenticada usa referencias del índice y
caché privada en cacheDir/private-photos/SHA256(uid)/photoId.jpg, hasta 8 MiB/UID.
Solo una sesión verificada puede leer su caché; al cambiar UID se cancelan
peticiones y memoria. Los metadatos sobreviven en preferencias separadas por UID.
La foto remota prevalece en listados; una baja remota muestra iniciales, aunque
el archivo local siga disponible para una nueva subida solicitada por la persona.

Origen predeterminado: `https://www.dispensalud.site`. Para validación inicial:

```powershell
.\gradlew.bat :app:assembleDebug -PphotoApiBaseUrl=https://app.dispensalud.site
```

Solo debug permite loopback/10.0.2.2 para pruebas locales; release conserva HTTPS
www. No se ha añadido otro permiso de Internet: ya existía. No hay cuentas de
servicio ni secretos backend en el APK. La key Firebase del cliente ya era pública.

## Pruebas

- Suite Android: 151 pruebas declaradas, 150 correctas y una omitida; incluye
  cinco nuevas PhotoHttpTest: bytes JPEG,
  conservación del original, cabeceras sin token en URL, rechazo de redirecciones,
  referencias content/file/blob/data/https rechazadas y fallo de conexión.
- Prueba instrumentada real `PrivatePhotoCrossClientTest`, coordinada con
  `scripts/photos_cross_test.mjs`: Android emulador Small_Phone, Auth/Firestore
  Emulator y Django en Windows, puerto 8004; nunca Firebase de producción.
- Android sube perfil/paciente azules ficticios y web muestra los píxeles. Web
  sustituye ambos con rojo ficticio; Android verifica referencia y píxeles rojos.
- Otra cuenta recibe 404, su caché no recupera la imagen anterior; salida bloquea
  cargas. Reabrir el repositorio conserva la referencia. Eliminación conserva
  el PNG local original y hace que web vuelva a iniciales.
- Se reinstaló el APK con install -r y se conservó un marcador privado ficticio.
  Una segunda prueba instrumentada, tras parar y reinstalar el APK con una foto
  compartida ya confirmada, lee esa foto desde metadatos y bytes privados SIN
  conexión al servidor de fotos; también conserva el PNG local antiguo.
  VersionCode 2; el esquema Room no cambia. No se desinstaló ni borró una cuenta
  real; el emulador se inició en modo read-only, sin tocar dispositivos físicos.
- Web: 44 pruebas Django, 10 de contrato JS, cuatro recorridos de regresión y el
  recorrido específico HTTP/navegador (incluye reinicio real de Django conservando
  shared, reemplazo, borrado, archivo inválido/grande y offline/reintento).

Reproducir (Android SDK, AVD propio ya arrancado, dependencias web instaladas):

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
cd D:\dispensalud-web\web
.\node_modules\.bin\firebase.cmd emulators:exec --config firebase.test.json --project demo-dispensalud-web --only auth,firestore "node D:/dispensalud-codex/scripts/photos_cross_test.mjs"
```

El orquestador apunta por defecto únicamente a emulator-5554, crea fixtures en
build/cache y usa adb reverse temporal. Los resultados y captura ficticia están
en `build/photos-cross/`, excluido de Git. Se preserva el FirebaseApp predeterminado
y se usan FirebaseApp con nombre y proyecto demo en la prueba.

## Confirmación posterior y publicación privada

El 16 de noviembre de 2026 el usuario confirmó que instaló la última versión de
fotos privadas en AWS y probó manualmente Android ↔ web con resultado correcto.
Web definitiva: https://www.dispensalud.site. Esa confirmación no sustituye los
informes locales ni constituye una medición nueva del servidor por este agente.
La publicación GitHub no conecta con AWS ni cambia Firebase, certificados o servicios.

Contrato completo en el repositorio web personal privado:
[FOTOS_PRIVADAS_CONTRATO.md](https://github.com/DanteDGRTX/DISPENSALUD-WEB/blob/feature/firebase-web/docs/FOTOS_PRIVADAS_CONTRATO.md).
Instalación Android, actualización sin borrar URI locales, reversión y procedencia
del APK en [PUBLICACION_PRIVADA.md](PUBLICACION_PRIVADA.md).
