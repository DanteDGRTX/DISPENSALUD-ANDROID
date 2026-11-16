# Presentación y perfiles Usuario / Cuidador

Actualización solicitada el 15 de noviembre de 2026 en `feature/antigravity-ui`.
Reemplaza las decisiones anteriores sobre cabecera, imagen de acceso y perfiles.
No se fusiona `master`, no se cambia Firebase, Room, la barra curva ni la demo.

## Pantallas

- Acceso: cabecera centrada Dispensalud / separador / TECSUP, lema Compose
  “Tu salud, nuestra prioridad” en dos líneas (solo “prioridad” azul), producto
  completo debajo y formulario a continuación. Se elimina la leyenda visible
  de referencia del acceso. El producto se adapta al alto, fuente y teclado.
- Acceso y registro: dos tarjetas de selección, Usuario y Cuidador. El perfil
  elegido se conserva al alternar ambos formularios. Recuperación conserva
  la cabecera y no exige elegir perfil para solicitar el enlace.
- Mi cuenta: mismo selector reutilizable; se puede cambiar la preferencia.
  Una cuenta restaurada sin perfil conocido recibe un diálogo de elección.
- Splash, bienvenida, Acerca de y cabeceras existentes: recursos corregidos
  compartidos. Las pantallas de equipo conservan “Sin dispositivo vinculado”.

Todo se empaqueta en recursos Android. Ninguna pantalla lee imágenes del PC
ni descarga imágenes. Los originales no se sobrescriben.

## Logos y recursos

El rectángulo de Dispensalud estaba en el PNG opaco. Se elimina solo el fondo
azul oscuro conectado al borde mediante flood fill; los blancos, azules y
huecos internos del símbolo se conservan. La placa blanca de TECSUP estaba
en Compose y se retira. El archivo ya tenía alfa. Se deriva una variante para
fondo oscuro con letras oscuras en blanco, conservando el emblema y el lema
azules; no se aplica un tinte global. Esta adaptación mantiene legible la
cabecera de la referencia. Los originales y sus hashes siguen intactos.

`tools/prepare_brand_assets.py` reproduce las copias; `brand_assets.json`
registra recortes, resolución, hash original y presentación. WebP sin pérdida:
producto 779×896 / 605 202 bytes, Dispensalud 281×246 / 9 208 bytes,
TECSUP 707×213 / 44 342 bytes. Se regeneran splash e iconos desde el mismo logo.

Las referencias de perfiles son JPEG RGB 2048×2048: sus cuadros grises son
píxeles, no transparencia. `tools/prepare_profile_icons.py` reconstruye los
contornos como VectorDrawable (y genera SVG de inspección en `app/build/`).
No se incluyen píxeles JPEG ni cuadros en los nuevos recursos, incluidos los
huecos internos. Usuario conserva persona enferma, símbolo de enfermedad,
adulto mayor con bastón y mano de apoyo; Cuidador conserva seis personas y
corazón. Se simplifican detalles para 64 dp de alto, con trazos cian uniformes
y halo azul discreto. Ambos usan viewport 320×256 y `ContentScale.Fit`.
`profile_assets.json` registra fuentes y hashes; no se modifican los JPEG.

```powershell
python tools/prepare_profile_icons.py --source 'C:\Users\Admin\Downloads'
```

Las tarjetas tienen igual espacio, altura mínima de 120 dp, borde y superficie
azules al seleccionar. Usan `selectableGroup` y rol `RadioButton` con etiqueta
única; las imágenes son decorativas dentro de la opción. A menos de 230 dp
disponibles o fuente mayor a 1,4 pasan a columna. Los formularios y el diálogo
permiten desplazamiento; el formulario conserva ajuste al teclado y foco.

## Persistencia y compatibilidad

La versión anterior solo conservaba `role` en `rememberSaveable` (Bundle);
no había columna de perfil en Room, documento Firestore, claim ni perfil
remoto en el repositorio de autenticación. Se mantiene el tipo String del
estado para normalizar valores restaurados: Familiar y Enfermera → Cuidador;
Usuario y Cuidador se conservan; desconocidos quedan sin selección.

Ahora `LocalProfilePreferences` guarda exclusivamente esta preferencia visual
en un archivo privado SharedPreferences separado. La clave usa SHA-256 del
UID completo de Firebase, sin correo ni contraseña. Solo tras autenticar se
asocia la selección provisional con ese UID. Cerrar sesión vacía el estado
observable y no borra preferencias ni datos. Cambiar de cuenta lee su propia
preferencia. Las lecturas normalizan alias conocidos sin alterar las demás
claves; desconocidos se conservan hasta que la persona elige.

No existe migración remota que ejecutar en esta etapa. Si una integración
posterior incorpora perfiles remotos, deberá aceptar los cuatro valores
históricos con el mismo mapeo, sin convertirlos en permisos. La identidad y
verificación siguen dependiendo solo de Firebase Auth; los repositorios y
bases Room siguen aislados por UID. No se toca Firestore ni sincronización.

Referencias: [selección accesible en Compose](https://developer.android.com/develop/ui/compose/components/radio-button)
y [preferencias locales de Android](https://developer.android.com/training/data-storage/shared-preferences).

## Validación

- `testDebugUnitTest`: **105 pruebas**, sin fallos, errores ni omitidas. Incluye
  normalización de valores, persistencia por UID, cambios de cuenta y borrador
  de selección sin acceso a cuentas; también la regresión de datos y navegación.
- `assembleDebug` y `assembleDebugAndroidTest`: compilación correcta con el JDK
  incluido en Android Studio. Hay avisos del acceso nativo de Robolectric con
  este JDK; no impiden la ejecución ni se introducen nuevos errores de Gradle.
- Android API 37 en `emulator-5556`, separado del emulador del usuario:
  **9 pruebas instrumentadas** correctas. Incluyen acceso/registro/recuperación,
  selección única accesible, teclado, marca, perfil, Acerca de y recorrido de
  pacientes/tratamientos/historial/alertas de demostración.
- Tras ajustar el recorte del efecto de toque y el foco del error de perfil,
  se repiten las **3 pruebas visuales afectadas**: correctas. Se repiten también
  a **320×568 dp y fuente 200 %**: **3 correctas**. Se revisan las capturas:
  sin fondos rectangulares en logos, sin cuadros en iconos, sin deformaciones
  y con botones alcanzables mediante desplazamiento incluso con teclado.
- Se verifican los cinco SHA-256 originales y el alfa 0–255 de ambos logos.

Capturas reales: `app/build/presentation-validation/normal/` y
`app/build/presentation-validation/font2-320/`, con acceso, selección,
teclado, registro, recuperación, perfil y Acerca de. Logs de compilación y
Android: `app/build/presentation-*.log`. APK:
`app/build/outputs/apk/debug/app-debug.apk`.

Los estados de perfil de las vistas previas son locales al APK de pruebas;
no se crean cuentas ni se envían correos reales desde las pruebas. No se
repite una prueba real contra Firebase ni una prueba en teléfono físico.
Se instala con `adb install -r` y se abre la versión actualizada en Small_Phone
(`emulator-5554`), conservando los datos. No hay configuración Firebase pendiente
por este cambio visual; la sincronización y el hardware siguen pendientes.
