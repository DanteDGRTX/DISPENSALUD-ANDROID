# Contrato del intermediario autenticado de IA para extracción de recetas (`v1`)

Fecha: 22 de noviembre de 2026  
Rama Android: `feature/android-ai-draft` (creada desde `5da2cbe`)

## 1. Propósito y límites de seguridad

La aplicación Android permite que una persona usuaria seleccione una imagen local de una receta médica (`content://`, `file://`, `android.resource://`) durante el alta o edición de un tratamiento y solicite un **borrador revisable**.

- **Sin llaves privadas en el cliente**: Ninguna clave del proveedor de IA (Gemini, OpenAI, Vertex AI, etc.) se incluye en el APK, `BuildConfig`, recursos, `local.properties` ni historial Git.
- **Sin decisiones clínicas ni escrituras automáticas**: La extracción devuelve exclusivamente un borrador (`PrescriptionExtractionDraft`). No diagnostica, no prescribe, no escribe en Room/Firestore por sí sola ni acciona ningún dispensador.
- **Revisión humana obligatoria**: La UI exige que la persona revise y marque explícitamente la confirmación de `medicamento`, `dosis` y `horarios` antes de permitir guardar el tratamiento (o que cambie a registro manual conservando lo escrito).
- **Sin respuestas fijas de demostración**: En modo demostración o sin sesión Firebase verificada (`email_verified == true`), el repositorio rechaza la solicitud con `ErrorCode.ACCESS_DENIED` e invita a usar el registro manual.

---

## 2. Endpoint del intermediario autenticado

El cliente Android utiliza el mismo origen configurado en `BuildConfig.PHOTO_API_BASE_URL` (`https://www.dispensalud.site` o `https://app.dispensalud.site` en producción; `http://127.0.0.1:<puerto>` o `http://10.0.2.2:<puerto>` únicamente en compilaciones `debug` para pruebas locales):

- **Método y ruta**: `POST /api/ai/v1/prescriptions/extract/`
- **Cabeceras enviadas por Android**:
  - `Authorization: Bearer <firebase_id_token>` (obligatoria; nunca en query string ni cookies)
  - `Content-Type: image/jpeg`
  - `Accept: application/json`
  - `Cache-Control: no-store`
  - `X-Dispensalud-Patient-Id: <patientId>` (`[A-Za-z0-9][A-Za-z0-9_-]{0,127}`)
  - `X-Dispensalud-Request-Id: <uuid>`
- **Cuerpo de la solicitud**:
  - Bytes binarios JPEG preprocesados en Android (`<= 1280 px` por lado, `<= 512 KiB`, orientación EXIF normalizada y sin metadatos EXIF).
- **Política HTTP del cliente (`PrescriptionAiHttp`)**:
  - `followRedirects = false`, `followSslRedirects = false`, `cache = null`.
  - Si el UID activo cambia o la sesión se cierra mientras la solicitud está en vuelo, todas las llamadas HTTP activas se cancelan inmediatamente (`transport.cancelAll()`) y cualquier respuesta tardía se descarta.
  - Ante `HTTP 401`, el repositorio fuerza una única renovación del ID token del mismo `FirebaseUser` verificado (`getIdToken(true)`).

---

## 3. Verificaciones requeridas en el servidor intermediario (Django / Backend)

1. **Autenticación Firebase**:
   - Verificar firma, expiración, `aud`/`iss` del proyecto Firebase (`dispensalud-130f5`), `sub` (`uid` válido) y `email_verified == true`.
2. **Validación de entrada**:
   - Rechazar métodos distintos de `POST`, `Content-Type` distinto de `image/jpeg` o cuerpos mayores a `512 KiB` (`HTTP 413`).
   - Validar el formato de `X-Dispensalud-Patient-Id`.
3. **Llamada al proveedor de IA desde el servidor**:
   - El servidor lee su credencial privada desde variables de entorno del servidor (nunca expuestas al cliente) e invoca al modelo multimodal con salida estructurada JSON.
   - No almacenar la imagen de la receta en directorios públicos.

---

## 4. Formato de respuesta JSON (`schemaVersion = 1`)

### Respuesta exitosa (`HTTP 200 OK`, `Content-Type: application/json`)

```json
{
  "schemaVersion": 1,
  "status": "complete",
  "provider": "gemini-2.5-flash",
  "draft": {
    "medicamento": "Losartán potásico 50 mg",
    "dosis": "1 comprimido cada 12 horas",
    "horarios": ["08:00", "20:00"],
    "fechaInicio": "2026-11-22",
    "fechaFin": "2026-11-29"
  },
  "missingFields": [],
  "warnings": [
    "Confirma la fecha de inicio con la indicación médica original."
  ]
}
```

### Extracción parcial / incompleta (`HTTP 200 OK`, `status = "partial"`)

Cuando uno o más campos requeridos (`medicamento`, `dosis`, `horarios`) no son legibles en la imagen pero al menos un campo pudo extraerse:

```json
{
  "schemaVersion": 1,
  "status": "partial",
  "provider": "gemini-2.5-flash",
  "draft": {
    "medicamento": "Metformina 850 mg",
    "dosis": null,
    "horarios": ["08:00"],
    "fechaInicio": null,
    "fechaFin": null
  },
  "missingFields": ["dosis"],
  "warnings": [
    "No se distinguió la dosis indicada; complétala manualmente."
  ]
}
```

Reglas de validación que aplica `PrescriptionAiCodec` en Android:
- `schemaVersion` debe ser `1`.
- `status` debe ser `"complete"` o `"partial"`.
- `medicamento` y `dosis`: opcionales (`null` o cadena no vacía `<= 200` caracteres).
- `horarios`: lista de 0 a 24 cadenas en formato 24h `HH:mm` sin duplicados.
- `fechaInicio` y `fechaFin`: opcionales (`null` o fecha ISO `AAAA-MM-DD`; si ambas están presentes, `fechaFin >= fechaInicio`).
- Si ningún campo del borrador tiene valor (`!draft.hasAnyField`), Android lo trata como error de validación y solicita reintentar o usar registro manual.

### Respuesta de error (`HTTP 4xx / 5xx`, `Content-Type: application/json`)

```json
{
  "error": {
    "code": "AI_UNAVAILABLE",
    "message": "El servicio de análisis de recetas no está disponible temporalmente. Registra el tratamiento manualmente."
  }
}
```
