# DispenSalud Android

**Tu salud, nuestra prioridad.**

DispenSalud ayuda a personas mayores y a sus familiares a organizar medicamentos,
horarios y registros de dosis. Integra Android, una web y un pastillero ESP32 con
cuatro compartimentos de retiro manual. El cuidador prepara la información;
Usuario encuentra una ficha elegida, textos grandes y pocas acciones principales.

- [Ficha del proyecto en Vitrina](https://vitrina.xrlabs.lat/proyectos/dispensalud).
- [Repositorio Android](https://github.com/DanteDGRTX/DISPENSALUD-ANDROID).
- [Web y API HTTPS](https://www.dispensalud.site).
- https://youtu.be/sv1U4It80nE
- [Videos de Funcionamiento](https://youtu.be/sv1U4It80nE).
## Entrega V3

Versión Android `1.10.0-elder-selection-logical-delete` (`versionCode 13`).

Cuidador conserva la gestión de varios pacientes y puede elegir cuál aparece en
Usuario mediante **Mostrar en Usuario**. Cambiar la elección reemplaza la ficha
visible, sin borrar a los demás. **Eliminar paciente** solicita confirmación y
realiza una baja lógica: el historial permanece conservado y los tratamientos
y recordatorios de esa ficha dejan de operar.

Usuario mantiene **Inicio, Mi pastillero y Avisos**, consulta su ficha elegida y
confirma manualmente una dosis mediante botones grandes. Seleccionar una
presentación no concede acceso a otras cuentas: Firebase identifica al usuario
y las reglas y API verifican el propietario.

## Funciones principales

- Firebase Authentication: acceso, verificación de correo, recuperación y cierre
  de sesión. Room mantiene los datos locales separados por UID.
- Pacientes con contacto de emergencia, notas y fotografías privadas. Elegir
  una foto local y subirla para compartirla con la web son pasos distintos.
- Tratamientos con medicamento, indicación, fechas y horarios. Agenda con IDs
  estables y reconciliación de pendientes en la zona `America/Lima`.
- Confirmación manual de tomas u omisiones, historial y alertas con estado de
  lectura. El paso del tiempo no confirma automáticamente una omisión.
- Sincronización con Firestore: cola durable, revisiones, conflictos y bajas
  lógicas. La interfaz muestra carga, vacío, pendientes y errores.
- Control del equipo autorizado: cuatro módulos, LEDs y buzzer según capacidades
  y estado informado por el firmware. Crear una orden no demuestra su ejecución
  física: la app espera el resultado del equipo.
- Inventario estimado por compartimento, contenido preparado por el cuidador,
  corrección de saldo y avisos de stock bajo. Cuando está configurado, una entrada
  de mano representa el retiro estimado de una unidad. **El sensor no confirma
  ingestión**. La confirmación manual es otra acción y no duplica el descuento.

Los módulos físicos siguen el orden **1 azul, 2 verde, 3 rojo y 4 amarillo**, con
números y etiquetas además del color. No se borran ni reasignan automáticamente
los datos históricos con otra numeración. El equipo no tiene motor de
dispensación ni medición del porcentaje de batería.

## IA integrada y revisión humana

**Gemini de Google** interviene dentro de los flujos de tratamiento y seguimiento:

1. **Borrador desde una receta fotografiada.** El cuidador elige la imagen,
   solicita la extracción y revisa los campos antes de aplicarlos y guardar.
   El resultado no se guarda automáticamente como una prescripción.
2. **Resumen del día.** La app obtiene cantidades de registros actuales y
   autorizados del paciente y solicita una síntesis informativa. Cambiar los
   datos o el paciente invalida una respuesta anterior.

Repository envía peticiones HTTPS autenticadas al backend de DispenSalud:
`POST /api/ai/v1/prescriptions/extract/` y `POST /api/ai/v1/care-summary/`.
La clave del proveedor permanece en el servidor, fuera del código y del APK.
La interfaz presenta carga, resultado revisable o error con reintento. No
reemplaza un fallo por una respuesta fija presentada como IA.

La IA no diagnostica, prescribe, confirma ingestión ni controla directamente
las luces o el buzzer. El resumen utiliza los registros disponibles en el
teléfono; sincronizar incorpora cambios de otros dispositivos. El contrato de
extracción está en [AI_PRESCRIPTION_CONTRACT.md](AI_PRESCRIPTION_CONTRACT.md).

## Tecnologías y arquitectura

| Responsabilidad | Implementación |
|---|---|
| Aplicación | Kotlin, Android SDK 37, Android mínimo 24 |
| Interfaz | Jetpack Compose, Material 3 y Navigation Compose |
| Estado y ciclo de vida | MVVM, ViewModel, StateFlow, Coroutines y `viewModelScope` |
| Dependencias | Hilt |
| Datos locales | Room, migraciones y repositorios por cuenta |
| Identidad y réplica privada | Firebase Authentication y Cloud Firestore |
| Servicios HTTPS | OkHttp y Repository, API de fotos, IA y dispositivos |
| Pruebas | JUnit, Robolectric, Compose UI, Android instrumentado y Lint |

Las pantallas observan estado y emiten acciones. ViewModel coordina las
operaciones y Repository accede a Room o al servicio correspondiente. Las
peticiones no dependen de recomposiciones. La sesión cancela trabajos y limpia
sus ViewModels al cambiar de cuenta.

```mermaid
flowchart LR
    UI[Compose] --> VM[ViewModel y StateFlow]
    VM --> R[Repository]
    R --> DB[Room por UID]
    R --> AUTH[Firebase Authentication]
    R --> FS[Firestore]
    R --> API[API HTTPS DispenSalud]
    API --> AI[Gemini]
    ESP[ESP32 por Wi-Fi] --> API
```

Android y la web consultan el mismo equipo autorizado mediante
`/api/devices/v1/`. No usan vinculación Bluetooth directa. Las claves del ESP32
no se incrustan en la app ni sustituyen el token de una persona.

## Capturas de la aplicación en uso

Capturas reales de Android con **datos ficticios de prueba**. Ilustran la
interfaz; no acreditan por sí solas una inferencia de IA o un ensayo físico.

| Cuidador y pacientes | Inicio de Usuario | Tratamiento e IA |
|---|---|---|
| ![Gestión de pacientes en Cuidador](assets/screenshots/cuidador-pacientes.png) | ![Inicio simplificado de Usuario](assets/screenshots/usuario-inicio.png) | ![Formulario de tratamiento con IA](assets/screenshots/tratamiento-ia.png) |

## Equipo y colaboradores

Integrantes y responsabilidades indicados por el equipo:

| Integrante | GitHub | Responsabilidad |
|---|---|---|
| Ronal Dante Gonzales Quispe | [DanteDGRTX](https://github.com/DanteDGRTX) | Jefe de proyecto y Desarrollador Full-Stack |
| Elizabeth Marcia Leonor Fernandez Espirilla | [marci0709](https://github.com/marci0709) | Diseño Front-End móvil |
| Leonel Josue Arenas Arias | [leonel10164](https://github.com/leonel10164) | Desarrollo Back-End móvil |
| Luis Gustavo Concepcion Quispe Salcedo | [luisgustavosalcedo53-sys](https://github.com/luisgustavosalcedo53-sys) | Desarrollo Back-End móvil y circuito electrónico |
| Paola Andrea Alejo Mendoza | [paolaalejo-gif](https://github.com/paolaalejo-gif) | Desarrollo Front-End móvil |

La relación describe al equipo; no atribuye commits, revisiones o pruebas
individuales que no estén documentadas en el historial real.

## Configuración y compilación

1. Abre el repositorio en Android Studio e instala SDK 37. El wrapper declara
   daemon JDK 25 en `gradle/gradle-daemon-jvm.properties`; utiliza un JDK y
   toolchain compatibles con la configuración del proyecto.
2. Configura el SDK en `local.properties`, excluido de Git. Descarga
   `app/google-services.json` para `com.dante.dispensalud` desde el proyecto
   Firebase autorizado. Este archivo local no se distribuye en Git.
3. Habilita Authentication con correo verificado y publica solo las reglas
   revisadas del proyecto elegido. No reemplaces reglas o índices ajenos.
4. Conserva `https://www.dispensalud.site` como API productiva. Las variantes
   locales de debug son para pruebas aisladas, no para el APK final.

```powershell
git clone https://github.com/DanteDGRTX/DISPENSALUD-ANDROID.git
cd DISPENSALUD-ANDROID
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
```

APK compilado: `app/build/outputs/apk/debug/app-debug.apk`. Instálalo como
actualización con la misma firma para conservar datos. Es una entrega debug de
pruebas, no una publicación en Google Play. APK, bases de datos, configuración
local y claves privadas permanecen fuera de Git.

Para repetir reglas e integración con Emulator Suite:

```powershell
npm ci
npm run test:sync
```

El proyecto de pruebas es `demo-dispensalud-sync`. Los informes generados quedan
en carpetas `build/` ignoradas. Fuera de Emulator Suite, la prueba que requiere
Firestore Emulator puede omitirse deliberadamente: no acredita Firebase real.

## Alcance de la entrega

La sincronización clínica opera con la app abierta y recupera su cola al volver
a abrirla. No se prometen alarmas persistentes o notificaciones del sistema con
la app cerrada sin una verificación específica.

Las pruebas de API o con un DeviceGateway de prueba **no son un ensayo del
montaje físico**. Luis debe comprobar sensores, botones, luces y buzzer con el
equipo. Las imágenes ilustrativas del pastillero no representan su saldo real.
Los registros son informativos y no equivalen a una evaluación clínica.

Los contratos e instrucciones técnicas anteriores se conservan en los archivos
existentes y en el historial. Sus resultados históricos no sustituyen la
validación de la versión que se esté ejecutando.

## Contenido solicitado para GitHub

- [x] Nombre, slogan y descripción del proyecto.
- [x] Stack tecnológico y arquitectura.
- [x] Componente de IA y explicación de su implementación.
- [x] Tres capturas de la app con datos ficticios.
- [x] [Videos de Funcionamiento](https://youtu.be/sv1U4It80nE).
- [x] [Ficha de DispenSalud en Vitrina](https://vitrina.xrlabs.lat/proyectos/dispensalud).
