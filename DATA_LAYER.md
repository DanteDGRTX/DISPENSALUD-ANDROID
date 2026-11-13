# Dispensalud: datos e integración

Trabajo en `feature/codex-data`, sin fusionar la rama de interfaz.

## Compilación

Se conservan AGP 9.3.3, Gradle 9.5.0, Kotlin/Compose 2.2.10, SDK 37 y minSdk 24 del proyecto base.
AGP 9 utiliza Kotlin integrado: no se agrega `org.jetbrains.kotlin.android` ni kapt.
Se añaden KSP 2.3.9, Hilt 2.59.2, Room 2.8.4, Retrofit 2.11.0,
coroutines 1.10.2 y lifecycle-viewmodel con la misma versión del lifecycle existente.
`java.time` utiliza core library desugaring para Android 24 y 25.
Retrofit queda disponible para una integración posterior: esta etapa no crea clientes HTTP,
URL base, credenciales, permisos de Internet ni servicios de IA.

Referencias de compatibilidad:
- https://developer.android.com/build/migrate-to-built-in-kotlin
- https://github.com/google/ksp/releases/tag/2.3.9
- https://github.com/google/dagger/releases/tag/dagger-2.59.2
- https://developer.android.com/jetpack/androidx/releases/room#2.8.4

En este equipo se encontró el SDK en `C:/Users/Admin/AppData/Local/Android/Sdk`.
`local.properties` se configura localmente y está excluido de Git. Se usa el JDK de Android Studio:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```
