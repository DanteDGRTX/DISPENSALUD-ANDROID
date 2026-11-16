# Recursos originales de Dispensalud

Integración del 15 de noviembre de 2026. Se comprobaron los nombres reales en
`D:\IMAGENES DISPENSALUD PAG WEB`: los tres solicitados **coinciden exactamente**.
No se corrigió su ortografía ni se renombró o sobrescribió ningún original.

| Original | Resolución y transparencia | Copia Android |
|---|---|---|
| `PillBox Pro blanco con carrusel azul.png` | 1536×1024, RGBA, alfa 0–254, amplios márgenes casi transparentes | `pillbox_pro.webp`, 779×896, 605 202 bytes |
| `TECSUO_LOGO-removebg-preview.png` | 727×343, RGBA, alfa 0–255, margen vertical y puntos casi invisibles fuera del logo | `brand_tecsup.webp`, 707×213, 55 406 bytes |
| `LOGO DISOENSALID.png` | 281×246, completamente opaco, fondo azul de marca y símbolo blanco | `brand_dispensalud.webp`, 281×246, 8 722 bytes |

**Actualización de presentación:** la entrega posterior sustituye las placas por
transparencia real y la composición horizontal de acceso por lema y producto
centrados. Véase [PRESENTATION_PROFILES.md](PRESENTATION_PROFILES.md) para los
recursos vigentes, los dos perfiles y su compatibilidad. Los tamaños de archivo
y decisiones visuales de abajo documentan la primera integración.

Las copias están en `app/src/main/res/drawable-nodpi/`. Los nombres de recursos
son minúsculos y no contienen espacios ni tildes. El APK incluye todas las imágenes;
no se utiliza el directorio original ni una URL para renderizarlas.

## Preparación

Se inspeccionaron visualmente los tres originales y sus copias. Se recortaron
márgenes casi transparentes, calculando el contenido con alfa mayor a 8 y reservando
24 píxeles alrededor del dispensador y 12 alrededor de TECSUP. El recorte conserva
todo el producto, la marca, el símbolo y el lema. El logo opaco de Dispensalud conserva
su rectángulo original y su fondo azul; su tamaño visual se equilibra con el de TECSUP.

El dispensador se redujo proporcionalmente a un máximo de 896 píxeles con Lanczos.
Los logos no se ampliaron. Se codificaron copias WebP sin pérdida, conservando
transparencia donde existe. Los tres archivos pasan de **1 642 265 a 669 330 bytes**
(aproximadamente 59 % menos), antes de las pequeñas variantes de splash e icono.

El texto oscuro original de TECSUP se presenta sobre una placa clara. No se tiñe
ni se modifica el logo para usarlo sobre el fondo oscuro de la aplicación.

`tools/prepare_brand_assets.py` reproduce las copias con Pillow:

```powershell
python tools/prepare_brand_assets.py --source 'D:\IMAGENES DISPENSALUD PAG WEB'
```

`design/brand_assets.json` registra tamaños, recortes, bytes y SHA-256 de los
originales. Se verificaron nuevamente esos hashes después de incorporarlos.
Pillow es una herramienta de preparación; no es una dependencia de Android ni
se ejecuta al abrir la app.

## Pantallas y componentes

- **Splash del sistema e icono de inicio:** logotipo original de Dispensalud dentro
  de un canvas seguro para la máscara de Android. En Android 12+ se incorpora
  TECSUP en el área de marca inferior. En versiones anteriores se usa el logo
  centrado en el fondo de arranque. No se añade una Activity ni una espera artificial.
- **Restauración de sesión:** ambos logos y el dispensador acompañan la carga.
- **Acceso:** ambos logos y producto completo sobre el formulario, con composición
  horizontal compacta. El producto utiliza 112–144 dp de altura según el espacio;
  con teclado baja a 68 dp. La imagen indica que es de referencia.
- **Registro, recuperación y verificación:** ambos logos, sin repetir la fotografía
  encima de campos que necesitan espacio.
- **Perfil / Mi cuenta:** ambos logos y acceso a Acerca de.
- **Acerca de:** ambos logos y explicación del alcance. Se abre como diálogo de
  pantalla completa y conserva la navegación/formulario que queda debajo.
- **Bienvenida de demostración:** ambos logos y vista compacta del PillBox Pro.
- **Inicio de cuenta:** vista compacta del producto en la tarjeta de equipo, incluso
  cuando todavía no hay pacientes. El registro de pacientes sigue siendo la acción
  prioritaria y la tarjeta no ocupa el lugar de sus datos.
- **Inicio de demostración / tarjeta del dispensador:** fotografía compacta en lugar
  del icono genérico; se mantienen los valores explícitamente ficticios de la demo.
- **Cabeceras de Inicio, Pacientes, formularios, Tratamientos, Historial y Alertas:**
  marca compacta de Dispensalud, sin repetir la fotografía ni ocupar las acciones.
- **Carga/error del espacio de cuenta:** identidad compacta sin modificar reintentos.

`BrandAssets.kt` concentra `DispensaludLogo`, `TecsupLogo`, `BrandLockup`,
`BrandTopTitle`, `PillBoxImage` y `PillBoxPreview`. Todos los elementos Compose usan
`ContentScale.Fit`, tamaños según su función y descripciones accesibles. La pareja
de logos puede pasar a dos filas con fuentes grandes. Las barras y Acerca de
adaptan su altura; los formularios conservan scroll, ajuste al teclado y foco.

Referencias de implementación:
[ajuste de imágenes en Compose](https://developer.android.com/develop/ui/compose/graphics/images/customize),
[splash de Android](https://developer.android.com/develop/ui/views/launch/splash-screen) y
[área segura de iconos](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive).

## Estado físico y datos

El producto es una ilustración de referencia. Su pantalla contiene cifras y un
nombre incrustados en la imagen original; no se interpretan como registros del
usuario. Las vistas de cuenta y las vistas previas mantienen **“Sin dispositivo
vinculado”**. Las tarjetas de demo siguen identificando sus valores como demo.

No se añaden conexiones físicas, hardware, IA, sincronización ni acceso a Firestore.
No se cambia autenticación, aislamiento por UID, repositorios, esquema Room o reglas.

## Verificación

Las pruebas locales de diseño cubren 320×568 dp y fuente al 200 %, verifican logos
visibles, campos/acciones alcanzables por desplazamiento y apertura/cierre de Acerca de.
Las pruebas instrumentadas recorren acceso, registro, recuperación, bienvenida,
tarjeta del equipo, perfil y Acerca de; el perfil usa un estado local de UI en el APK
de pruebas, sin autenticar ni crear usuarios de Firebase.

Los informes y capturas locales quedan en `app/build/brand-validation/`, y el
informe unitario en `app/build/reports/tests/testDebugUnitTest/index.html`.
La validación Android se ejecuta en `emulator-5556`, separado del emulador que usa
el usuario. Los recursos también se comprobaron dentro del ZIP del APK.

Resultados reales:

| Comprobación | Resultado |
|---|---|
| `testDebugUnitTest` | **101 pruebas**, 0 fallos, 0 errores, 0 omitidas |
| `assembleDebug` | **BUILD SUCCESSFUL** |
| Suite Android en el AVD separado, API 37 | **8 pruebas aprobadas** |
| Recorrido de marca/perfil con fuente del sistema al 200 % | **2 pruebas aprobadas**, con imágenes y acciones accesibles |
| Capturas revisadas | Splash nativo, acceso, registro, recuperación, bienvenida demo, tarjeta del equipo, perfil y Acerca de |
| Recursos dentro del APK y hashes de origen | Verificados; originales sin cambios |
| Actualización e inicio en Small_Phone | `adb install -r`: Success; `am start -W`: Status ok, sin borrar datos |

Las capturas de perfil son una vista previa de UI con nombre/correo ficticios,
no una cuenta creada en Firebase. Se conservaron las pruebas existentes de Auth,
aislamiento por cuenta y demostración. El búfer de crash consultado durante el
arranque estaba vacío. Las capturas Android esperan la transición de ventana antes
de leer el framebuffer, para comprobar también los diálogos completos.

Informes: `instrumented-run.txt` (suite), `instrumented-brand-final.txt` (recorrido
de marca) e `instrumented-font-2.txt` (fuente 200 %) dentro de `app/build/brand-validation/`.
Las capturas normales están en `emulator-normal/` y las de fuente grande en
`emulator-font-2/`, dentro de esa misma carpeta.

APK: `app/build/outputs/apk/debug/app-debug.apk`.
