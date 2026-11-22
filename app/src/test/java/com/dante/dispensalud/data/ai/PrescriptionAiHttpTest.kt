package com.dante.dispensalud.data.ai

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrescriptionAiHttpTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun localRecipeImage(): File {
        val file = File(context.cacheDir, "recipe-test.png")
        val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    @Test
    fun `envia JPEG comprimido con Bearer y parsea borrador completo sin secretos en URL`() = runBlocking {
        val source = localRecipeImage()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json; charset=utf-8")
                    .setBody(
                        """
                        {
                          "schemaVersion": 1,
                          "status": "complete",
                          "provider": "gemini-2.5-flash",
                          "draft": {
                            "medicamento": "Losartán 50 mg",
                            "dosis": "1 tableta cada 12 horas",
                            "horarios": ["20:00", "08:00"],
                            "fechaInicio": "2026-11-22",
                            "fechaFin": "2026-11-29"
                          },
                          "missingFields": [],
                          "warnings": ["Verifica la concentración con la receta física."]
                        }
                        """.trimIndent(),
                    ),
            )
            val auth = LocalTestAuth().apply { verify("uid-ai-1") }
            val http = PrescriptionAiHttp(server.url("/").toString(), client, allowLocal = true)
            val repository = RemotePrescriptionAssistantRepository(
                context = context,
                sessions = auth,
                transport = http,
                tokenProvider = { _, _ -> "token-secreto-ai" },
            )

            val result = repository.extractFromImage("patient-1", Uri.fromFile(source).toString())
            assertTrue(result is AppResult.Success)
            val draft = (result as AppResult.Success).data
            assertTrue(draft.isComplete)
            assertEquals("Losartán 50 mg", draft.medicamento)
            assertEquals("1 tableta cada 12 horas", draft.dosis)
            assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)), draft.horarios)
            assertEquals(LocalDate.of(2026, 11, 22), draft.fechaInicio)
            assertEquals(LocalDate.of(2026, 11, 29), draft.fechaFin)
            assertEquals(listOf("Verifica la concentración con la receta física."), draft.advertencias)

            val request = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("POST", request.method)
            assertEquals("/api/ai/v1/prescriptions/extract/", request.path)
            assertFalse(request.path!!.contains("token"))
            assertEquals("Bearer token-secreto-ai", request.getHeader("Authorization"))
            assertEquals("no-store", request.getHeader("Cache-Control"))
            assertEquals("patient-1", request.getHeader("X-Dispensalud-Patient-Id"))
            assertEquals("image/jpeg", request.getHeader("Content-Type")?.substringBefore(';'))
            val uploaded = request.body.readByteArray()
            assertEquals(0xFF, uploaded[0].toInt() and 0xFF)
            assertEquals(0xD8, uploaded[1].toInt() and 0xFF)
        } finally {
            source.delete()
        }
    }

    @Test
    fun `parsea extraccion parcial e identifica campos faltantes`() {
        val draft = PrescriptionAiCodec.parseResponse(
            """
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
              "warnings": ["Dosis ilegible en la fotografía."]
            }
            """.trimIndent(),
        )
        assertFalse(draft.isComplete)
        assertTrue(draft.hasAnyField)
        assertEquals("Metformina 850 mg", draft.medicamento)
        assertNull(draft.dosis)
        assertEquals(listOf("dosis"), draft.missingRequiredFields)
    }

    @Test
    fun `rechaza respuestas sin campos utiles horarios invalidos o redirecciones`() {
        assertThrows(PrescriptionAiFailure::class.java) {
            PrescriptionAiCodec.parseResponse(
                """{"schemaVersion":1,"status":"partial","draft":{"medicamento":null,"dosis":null,"horarios":[]}}""",
            )
        }
        assertThrows(PrescriptionAiFailure::class.java) {
            PrescriptionAiCodec.parseResponse(
                """{"schemaVersion":1,"status":"complete","draft":{"medicamento":"A","dosis":"1","horarios":["08:00","08:00"]}}""",
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PrescriptionAiHttp("https://evil.example.test/", client)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PrescriptionAiHttp("https://www.dispensalud.site/", OkHttpClient.Builder().followRedirects(true).build())
        }
    }

    @Test
    fun `rechaza sesion sin verificar URLs externas y renueva token ante 401`() = runBlocking {
        val source = localRecipeImage()
        try {
            val auth = LocalTestAuth()
            val http = PrescriptionAiHttp(server.url("/").toString(), client, allowLocal = true)
            var refreshes = 0
            val repository = RemotePrescriptionAssistantRepository(
                context = context,
                sessions = auth,
                transport = http,
                tokenProvider = { _, force ->
                    if (force) refreshes++
                    if (force) "token-renovado" else "token-vencido"
                },
            )

            // Sin sesión verificada (ej. modo demo o sesión cerrada):
            val unauthenticated = repository.extractFromImage("patient-1", Uri.fromFile(source).toString())
            assertTrue(unauthenticated is AppResult.Failure)
            assertEquals(ErrorCode.ACCESS_DENIED, (unauthenticated as AppResult.Failure).error.code)

            // Con sesión verificada pero URI remota no permitida:
            auth.verify("uid-ai-2")
            val remoteUriResult = repository.extractFromImage("patient-1", "https://example.com/receta.jpg")
            assertTrue(remoteUriResult is AppResult.Failure)
            assertEquals(ErrorCode.VALIDATION, (remoteUriResult as AppResult.Failure).error.code)

            // Respuesta 401 seguida de 200 tras renovar token:
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Token expirado"}}"""))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"schemaVersion":1,"status":"complete","draft":{"medicamento":"Enalapril 10 mg","dosis":"1 tableta","horarios":["09:00"]}}""",
                    ),
            )
            val retried = repository.extractFromImage("patient-1", Uri.fromFile(source).toString())
            assertTrue(retried is AppResult.Success)
            assertEquals(1, refreshes)
            assertEquals("Enalapril 10 mg", (retried as AppResult.Success).data.medicamento)
        } finally {
            source.delete()
        }
    }

    @Test
    fun `maneja errores HTTP cambio de cuenta cancelacion y validaciones del codec`() = runBlocking {
        val source = localRecipeImage()
        try {
            val auth = LocalTestAuth().apply { verify("uid-ai-3") }
            val http = PrescriptionAiHttp(server.url("/").toString(), client, allowLocal = true)
            val repository = RemotePrescriptionAssistantRepository(
                context = context,
                sessions = auth,
                transport = http,
                tokenProvider = { _, _ -> "token-ai-3" },
                scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )

            // Cambio de cuenta revoca llamadas activas:
            auth.verify("uid-ai-4")
            http.cancelAll()

            // Respuestas HTTP 403, 503, 413, 429 y 500 sin cuerpo JSON:
            for (code in listOf(403, 503, 413, 429, 500)) {
                server.enqueue(MockResponse().setResponseCode(code).setBody("error-plano"))
                val res = repository.extractFromImage("patient-1", Uri.fromFile(source).toString())
                assertTrue("Código $code debe fallar", res is AppResult.Failure)
            }

            // Content-Type inválido en 200:
            server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/plain").setBody("{}"))
            assertTrue(repository.extractFromImage("patient-1", Uri.fromFile(source).toString()) is AppResult.Failure)

            // Validaciones adicionales del codec:
            for (badJson in listOf(
                "no-es-json",
                """{"schemaVersion":2,"status":"complete","draft":{}}""",
                """{"schemaVersion":1,"status":"unknown","draft":{}}""",
                """{"schemaVersion":1,"status":"complete"}""",
                """{"schemaVersion":1,"status":"complete","draft":{"medicamento":"A","horarios":["99:99"]}}""",
                """{"schemaVersion":1,"status":"complete","draft":{"medicamento":"A","fechaInicio":"no-fecha"}}""",
                """{"schemaVersion":1,"status":"complete","draft":{"medicamento":"A","fechaInicio":"2026-11-22","fechaFin":"2026-11-20"}}""",
            )) {
                assertThrows(PrescriptionAiFailure::class.java) { PrescriptionAiCodec.parseResponse(badJson) }
            }

            // Fallo de red al cerrar el servidor:
            server.shutdown()
            val networkFail = repository.extractFromImage("patient-1", Uri.fromFile(source).toString())
            assertTrue(networkFail is AppResult.Failure)
            assertEquals(ErrorCode.REMOTE, (networkFail as AppResult.Failure).error.code)
        } finally {
            source.delete()
        }
    }
}
