package no.nav.samordning.hendelser.common.config

import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@ExtendWith(OutputCaptureExtension::class)
class TomcatAccessLogConfigTest {
    private val mapper = jacksonObjectMapper()

    @Test
    fun `logs completed HTTP requests as JSON without sensitive request data`(output: CapturedOutput) {
        val loggedPaths = mapOf(
            "/resource/12345678901" to 200,
            "/unauthorized" to 401,
            "/missing" to 404,
            "/async" to 503,
            "/actuator/health" to 200,
            "/actuator/health/liveness/details" to 200,
            "/actuator/prometheus/details" to 200
        )
        val excludedPaths = mapOf(
            "/actuator/health/liveness" to 200,
            "/actuator/health/readiness" to 200,
            "/actuator/prometheus" to 200
        )
        val ipHeaders = mapOf(
            "Forwarded" to "for=\"[2001:db8::1]:4711\";proto=https;by=192.0.2.10",
            "X-Forwarded-For" to "2001:db8::1, 192.0.2.10",
            "X-Real-IP" to "2001:db8::1",
            "X-Forwarded-Host" to "api.example.test",
            "X-Forwarded-Proto" to "https",
            "X-Forwarded-Port" to "443"
        )
        val factory = TomcatServletWebServerFactory(0)
        TomcatAccessLogConfig().customize(factory)
        val server = factory.getWebServer({ context ->
            context.addServlet("test", object : HttpServlet() {
                override fun doGet(request: HttpServletRequest, response: HttpServletResponse) {
                    when (request.requestURI) {
                        "/unauthorized" -> response.status = 401
                        "/missing" -> response.status = 404
                        "/async" -> {
                            val async = request.startAsync()
                            async.start {
                                (async.response as HttpServletResponse).status = 503
                                async.response.writer.write("unavailable")
                                async.complete()
                            }
                        }
                        else -> response.writer.write("ok")
                    }
                }
            }).apply {
                addMapping("/*")
                setAsyncSupported(true)
            }
        })

        try {
            server.start()
            HttpClient.newHttpClient().use { client ->
                (excludedPaths + loggedPaths)
                    .forEach { (path, status) ->
                        val request = HttpRequest.newBuilder(
                            URI("http://localhost:${server.port}$path?secret=query-secret")
                        )
                            .timeout(Duration.ofSeconds(10))
                            .header("Authorization", "Bearer token-secret")
                            .header("Cookie", "session=cookie-secret")
                            .apply {
                                if (path != "/missing") {
                                    ipHeaders.forEach { (name, value) -> header(name, value) }
                                }
                            }
                            .GET()
                            .build()
                        assertEquals(status, client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode())
                    }
            }

            await().atMost(Duration.ofSeconds(5)).untilAsserted {
                val lines = output.out.lineSequence().filter { it.startsWith("{") && it.contains("\"log_type\":\"access\"") }
                    .toList()
                assertEquals(loggedPaths.size, lines.size)
                val events = lines.map { mapper.readTree(it) }.associateBy { it.path("path").asString() }
                excludedPaths.keys.forEach { assertFalse(events.containsKey(it), "Access log must not contain $it") }
                loggedPaths.mapKeys { (path, _) -> path.replace("12345678901", "*****") }
                    .forEach { (path, status) ->
                        val event = events.getValue(path)
                        assertEquals("GET", event.path("method").asString())
                        assertEquals(status, event.path("status_code").asInt())
                        assertTrue(event.path("elapsed_time").isNumber)
                        assertTrue(event.path("elapsed_time").asLong() >= 0)
                        assertFalse(event.path("@timestamp").asString().isBlank())
                        val remoteIp = event.path("remote_ip").asString()
                        assertFalse(remoteIp.isBlank())
                        assertTrue(InetAddress.getByName(remoteIp).isLoopbackAddress)
                        assertFalse(event.path("remote_host").asString().isBlank())
                        assertEquals(InetAddress.getLocalHost().hostAddress, event.path("local_ip").asString())
                        assertEquals(server.port.toString(), event.path("local_port").asString())
                        ipHeaders.forEach { (name, value) ->
                            val field = name.lowercase().replace('-', '_')
                            assertEquals(if (path == "/missing") "-" else value, event.path(field).asString())
                        }
                    }
                assertEquals(11, events.getValue("/async").path("content_length").asInt())
                val accessLog = lines.joinToString("\n")
                listOf("query-secret", "token-secret", "cookie-secret", "12345678901", "unavailable")
                    .forEach { assertFalse(accessLog.contains(it), "Access log must not contain $it") }
            }
        } finally {
            server.stop()
            server.destroy()
        }
    }
}
