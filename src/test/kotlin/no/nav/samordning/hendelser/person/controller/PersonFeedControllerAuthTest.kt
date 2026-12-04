package no.nav.samordning.hendelser.person.controller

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
import no.nav.pensjonsamhandling.maskinporten.validation.MaskinportenValidator
import no.nav.pensjonsamhandling.maskinporten.validation.config.Environment
import no.nav.pensjonsamhandling.maskinporten.validation.test.MaskinportenValidatorTokenGenerator
import no.nav.samordning.hendelser.common.consumer.TpConsumer
import no.nav.samordning.hendelser.common.security.support.SCOPE_SAMORDNING
import no.nav.samordning.hendelser.config.IntegrationTest
import no.nav.samordning.hendelser.person.controller.PersonFeedController.Companion.PERSON_FEED_PATH
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.net.URI
import java.time.Instant
import java.util.Date

@IntegrationTest
@Import(PersonFeedControllerAuthTest.ExpiredTokenConfiguration::class)
class PersonFeedControllerAuthTest {

    @Autowired
    private lateinit var tokenGenerator: MaskinportenValidatorTokenGenerator

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockkBean
    private lateinit var tpConsumer: TpConsumer

    @Test
    fun `gyldig maskinporten token gir tilgang til personfeeden`() {
        assertFeedAccessible(tokenGenerator.generateToken(SCOPE_SAMORDNING, ORGNR).serialize())
    }

    @Test
    fun `manglende token gir ikke tilgang til personfeeden`() {
        assertTokenRejected(null, HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `ugyldig tokenformat gir ikke tilgang til personfeeden`() {
        assertTokenRejected("ikke-et-jwt", HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `token signert med en ukjent nokkel gir ikke tilgang til personfeeden`() {
        val token = MaskinportenValidatorTokenGenerator()
            .generateToken(SCOPE_SAMORDNING, ORGNR)
            .serialize()

        assertTokenRejected(token, HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `utlopt token gir ikke tilgang selv med en betrodd signatur`() {
        assertTokenRejected(tokenWithExpiration(Instant.now().minusSeconds(300)), HttpStatus.UNAUTHORIZED)
        assertFeedAccessible(tokenWithExpiration(Instant.now().plusSeconds(300)))
    }

    @Test
    fun `token med feil scope gir ikke tilgang til personfeeden`() {
        val token = tokenGenerator.generateToken("nav:annet-scope", ORGNR).serialize()

        assertTokenRejected(token, HttpStatus.FORBIDDEN)
    }

    @Test
    fun `organisasjon uten tilgang til tpordningen far ikke personfeeden`() {
        every { tpConsumer.validateOrganisation(ORGNR, TPNR) } returns false

        getFeed(tokenGenerator.generateToken(SCOPE_SAMORDNING, ORGNR).serialize()).andExpect {
            status { isForbidden() }
            content { string(not(containsString("\"hendelser\""))) }
        }

        verify(exactly = 1) { tpConsumer.validateOrganisation(ORGNR, TPNR) }
    }

    private fun getFeed(token: String?) =
        mockMvc.get(PERSON_FEED_PATH) {
            param("tpnr", TPNR)
            if (token != null) {
                headers { setBearerAuth(token) }
            }
        }

    private fun assertFeedAccessible(token: String) {
        every { tpConsumer.validateOrganisation(ORGNR, TPNR) } returns true

        getFeed(token).andExpect {
            status { isOk() }
            content { contentType(MediaType.APPLICATION_JSON) }
            jsonPath("$.hendelser[0].fnr") { value("01016600000") }
            jsonPath("$.hendelser[0].meldingskode") { value("FODSELSNUMMER") }
        }

        verify(exactly = 1) { tpConsumer.validateOrganisation(ORGNR, TPNR) }
    }

    private fun assertTokenRejected(token: String?, expectedStatus: HttpStatus) {
        getFeed(token).andExpect {
            status { isEqualTo(expectedStatus.value()) }
            content { string(not(containsString("\"hendelser\""))) }
        }

        verify(exactly = 0) { tpConsumer.validateOrganisation(any(), any()) }
    }

    private fun tokenWithExpiration(expiration: Instant): String {
        val claims = JWTClaimsSet.Builder(tokenGenerator.generateToken(SCOPE_SAMORDNING, ORGNR).jwtClaimsSet)
            .issuer(expirationEnvironment.baseURL.toString())
            .issueTime(Date.from(Instant.now().minusSeconds(600)))
            .expirationTime(Date.from(expiration))
            .build()

        return SignedJWT(
            JWSHeader.Builder(JWSAlgorithm.RS256).keyID(expirationKey.keyID).build(),
            claims
        ).apply {
            sign(RSASSASigner(expirationKey))
        }.serialize()
    }

    @TestConfiguration(proxyBeanMethods = false)
    class ExpiredTokenConfiguration {
        @Bean
        fun expiredTokenValidator() = MaskinportenValidator(environment = expirationEnvironment).apply {
            jwkSet = ImmutableJWKSet(JWKSet(expirationKey.toPublicJWK()))
        }
    }

    companion object {
        private const val ORGNR = "889600001"
        private const val TPNR = "5000"
        private val expirationEnvironment = Environment.Custom(URI("https://person-feed-maskinporten.test/").toURL())
        private val expirationKey = RSAKeyGenerator(2048).keyID("person-feed-expiration").generate()
    }
}
