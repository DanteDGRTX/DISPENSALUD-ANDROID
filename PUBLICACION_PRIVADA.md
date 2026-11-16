# Entrega privada de fotos — 16 de noviembre de 2026

Repositorio: https://github.com/DanteDGRTX/DISPENSALUD-ANDROID (privado).
Rama principal: `master`; desarrollo conservado en `feature/codex-data`.
Web: https://www.dispensalud.site. Código web:
https://github.com/DanteDGRTX/DISPENSALUD-WEB (privado).

## Alcance y procedencia

El APK solicitado `DispenSalud-1.1-www-debug.apk` corresponde al código probado
`0689ec0bfe254b2159994a5d6f617f1fa5e959b2`, después de la implementación de fotos
`335ce1a4b86c4426ec0c8205b5cf5a6334bfd74d`. Los cambios de publicación posteriores
actualizan documentación y exclusiones, sin cambiar el runtime del APK.

Versión `1.1-private-photos`, versionCode 2, package `com.dante.dispensalud`.
Firma Android Debug; prototipo de pruebas, no entrega Play Store.
SHA-256 del APK:

```text
5ac8ee288a59cac91160b858ba64e907d6e6fb597638ffbf6496bc42243b8bbf
```

La etiqueta nueva `prototipo-fotos-privadas-20261116` conserva esta entrega. No
sobrescribe `prototipo-funcional-v1` ni `prototipo-v1.0`. El APK y su checksum se
adjuntan a la Release privada; no se versionan APK, builds ni claves de firma.

## Ejecutar y configurar

Seguir [README.md](README.md): Android Studio, SDK API 37, mínimo API 24 y toolchain
Gradle/Java declarada en el proyecto. Cada equipo configura su propio
`local.properties` y obtiene `app/google-services.json` del propietario Firebase;
ambos están excluidos. No copiar credenciales administrativas a la aplicación.

El proyecto configurado es `dispensalud-130f5`. Firebase Authentication con correo
verificado proporciona identidad; Firestore conserva datos privados por UID.
La API de fotos usa HTTPS `https://www.dispensalud.site`, no Firebase Storage.
No se deben volver a publicar reglas ni modificar un proyecto Firebase existente
como parte de compilar o publicar este repositorio.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
# Variante de validación inicial, solo debug:
.\gradlew.bat :app:assembleDebug -PphotoApiBaseUrl=https://app.dispensalud.site
```

Sin la configuración local Firebase no se genera el APK. No se distribuye una
configuración falsa que pudiera apuntar inadvertidamente a otro proyecto.

## Fotos y sincronización

[PRIVATE_PHOTOS.md](PRIVATE_PHOTOS.md) separa perfil y paciente y describe la API
v1 de subida/lectura/sustitución/eliminación. Django verifica el ID token y la
propiedad del paciente; el índice comparte referencias opacas. Firestore conserva
`patients.body.foto:null`, sin cambios de reglas por este contrato.

La selección y las URI locales antiguas no se borran ni se migran automáticamente.
La subida requiere acción explícita y el paciente debe existir en Firestore.
La caché de fotos remotas queda separada por UID y el cambio de cuenta cancela las
solicitudes. Los datos clínicos siguen el contrato en [FIRESTORE_SYNC.md](FIRESTORE_SYNC.md).

## Instalar, actualizar y revertir Android

1. Descargar APK y checksum de la Release privada y comprobar SHA-256 antes de
   instalar. No reenviar fotos, tokens ni archivos de configuración con el APK.
2. Actualizar con la misma firma, sin desinstalar ni borrar datos. Por ADB:
   `adb install -r DispenSalud-1.1-www-debug.apk`. El certificado debe coincidir con
   la app instalada. Si difiere, detenerse y resolver la firma; no desinstalar para
   forzar la instalación. No se incluyen claves privadas en GitHub.
3. Comprobar sesión, pacientes, sincronización, fotos y conservación de URI locales.
   No usar dispositivos con datos personales para pruebas destructivas.
4. Ante fallo, conservar datos y detener la actualización. Una reversión de APK
   requiere firma compatible, versionCode permitido y esquema Room compatible;
   no se promete que Android permita un downgrade ni se indica borrar Room.
   Mantener el APK anterior y preparar una corrección compatible antes de reemplazar.

Instalación/actualización/reversión del servidor en el repositorio web:
[guía](https://github.com/DanteDGRTX/DISPENSALUD-WEB/blob/feature/firebase-web/deploy/release/inputs/docs/INSTALACION_Y_REVERSI%C3%93N.md).
Al cambiar releases se conservan `shared/private-photos`, la clave Django y el
servicio existente. No se incluye ningún respaldo privado del servidor.

## Evidencia y límites

Pruebas automatizadas locales: 150 correctas, una omitida y dos instrumentadas
coordinadas con navegador y emuladores. Los detalles y recorridos reproducibles
están en README/PRIVATE_PHOTOS; usan imágenes y cuentas ficticias. La confirmación
manual del usuario del 16/11/2026 acredita su prueba AWS ↔ Android/web correcta;
esta publicación no repite ese acceso ni modifica infraestructura.

La revisión de archivos actuales y del historial alcanzable no encontró llaves,
tokens, cuentas de servicio, `google-services.json`, `local.properties`, bases,
logs ni builds versionados. Las credenciales literales de fixtures pertenecen a
pruebas aisladas. Es una revisión estática, no una garantía absoluta de ausencia de
todo secreto. No se reescribe historial ni se fuerza ningún push.

Pendientes: integración/validación del hardware real, batería/stock/dispensación,
IA/OCR, notificaciones persistentes y publicación Play Store con firma de
distribución, privacidad y requisitos de tienda. Se conservan los avisos y la
procedencia de marcas en [design/BRAND_ASSETS.md](design/BRAND_ASSETS.md).
