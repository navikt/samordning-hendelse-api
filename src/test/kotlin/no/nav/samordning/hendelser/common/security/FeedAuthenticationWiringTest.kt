package no.nav.samordning.hendelser.common.security

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.ninjasquad.springmockk.MockkBean
import io.mockk.every
import io.mockk.verify
import io.zonky.test.db.AutoConfigureEmbeddedDatabase
import no.nav.pensjonsamhandling.maskinporten.validation.MaskinportenValidator
import no.nav.pensjonsamhandling.maskinporten.validation.config.Environment
import no.nav.samordning.hendelser.common.consumer.TpConsumer
import no.nav.samordning.hendelser.common.security.support.SCOPE_SAMORDNING
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Instant
import java.util.Date
import java.util.UUID

@SpringBootTest(properties = ["spring.kafka.listener.auto-startup=false"])
@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@AutoConfigureMockMvc
class FeedAuthenticationWiringTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired(required = false)
    private var validators: List<MaskinportenValidator> = emptyList()

    @MockkBean
    private lateinit var tpConsumer: TpConsumer

    @BeforeEach
    fun configureTestKeys() {
        // Change only key trust; production must register the validators and interceptor itself.
        validators.forEach {
            it.jwkSet = ImmutableJWKSet(JWKSet(key.toPublicJWK()))
        }
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "/hendelser/personer",
        "/hendelser/vedtak",
        "/hendelser/ytelser",
        "/hendelser/manglendeRefusjonskrav"
    ])
    fun `feed rejects requests without a token`(path: String) {
        mockMvc.get(path) {
            param("tpnr", TPNR)
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.hendelser") { doesNotExist() }
        }

        verify(exactly = 0) { tpConsumer.validateOrganisation(any(), any()) }
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "/hendelser/personer",
        "/hendelser/vedtak",
        "/hendelser/ytelser",
        "/hendelser/manglendeRefusjonskrav"
    ])
    fun `feed accepts a valid token for an authorised organisation`(path: String) {
        every { tpConsumer.validateOrganisation(ORGNR, TPNR) } returns true

        mockMvc.get(path) {
            param("tpnr", TPNR)
            headers { setBearerAuth(validToken()) }
        }.andExpect {
            status { isOk() }
            content { contentType(MediaType.APPLICATION_JSON) }
            jsonPath("$.hendelser") { isArray() }
        }

        verify(exactly = 1) { tpConsumer.validateOrganisation(ORGNR, TPNR) }
    }

    private fun validToken(): String {
        val now = Instant.now()
        val claims = JWTClaimsSet.Builder()
            .issuer(Environment.Prod.baseURL.toString())
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .jwtID(UUID.randomUUID().toString())
            .claim("client_id", "feed-authentication-test")
            .claim("client_amr", "private_key_jwt")
            .claim("scope", SCOPE_SAMORDNING)
            .claim("consumer", mapOf("authority" to "iso6523-actorid-upis", "ID" to "0192:$ORGNR"))
            .build()

        return SignedJWT(
            JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(),
            claims
        ).apply {
            sign(RSASSASigner(key))
        }.serialize()
    }

    companion object {
        private const val ORGNR = "889600001"
        private const val TPNR = "5000"
        private val key = RSAKeyGenerator(2048).keyID("feed-authentication-wiring").generate()
    }
}
