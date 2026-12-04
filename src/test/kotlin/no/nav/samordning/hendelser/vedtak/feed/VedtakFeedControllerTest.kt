package no.nav.samordning.hendelser.vedtak.feed

import no.nav.pensjonsamhandling.maskinporten.validation.test.MaskinportenValidatorTokenGenerator
import no.nav.samordning.hendelser.common.security.support.SCOPE_SAMORDNING
import no.nav.samordning.hendelser.config.IntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

@IntegrationTest
internal class VedtakFeedControllerTest {

    @Autowired
    private lateinit var maskinportenValidatorTokenGenerator: MaskinportenValidatorTokenGenerator

    @Autowired
    private lateinit var mockMvc: MockMvc

    @ParameterizedTest
    @CsvSource(
        "/hendelser, /hendelser/vedtak",
        "/hendelser?, /hendelser/vedtak",
        "/hendelser?tpnr=3010&sekvensnummer=910&antall=100&side=0, /hendelser/vedtak?tpnr=3010&sekvensnummer=910&antall=100&side=0"
    )
    fun `legacy endpoint redirects with query string preserved`(url: String, expectedLocation: String) {
        mockMvc.get(url).andExpect {
            status { isEqualTo(301) }
            header { string(HttpHeaders.LOCATION, expectedLocation) }
        }
    }

    @ParameterizedTest(name = "Valid requests returns ok with content")
    @ValueSource(strings = [URL_VEDTAK, URL_TP_YTELSER])
    fun `valid requests returns ok with content`(url: String) {
        mockMvc.get(url) {
            headers {
                setBearerAuth(maskinportenValidatorTokenGenerator.generateToken(SCOPE_SAMORDNING, "889640782").serialize())
            }
        }.andDo { print() }
        .andExpect {
            status { isOk() }
            content { contentType(MediaType.APPLICATION_JSON) }
        }
    }

    @ParameterizedTest(name = "Service should not accept too large requests")
    @ValueSource(strings = [URL_VEDTAK, URL_TP_YTELSER])
    fun `service shouldnt accept too large requests`(url: String) {
        mockMvc.get(url) {
            headers {
                setBearerAuth(maskinportenValidatorTokenGenerator.generateToken(SCOPE_SAMORDNING, "889640782").serialize())
            }
            param("antall", "10001")
        }.andDo {
            print()
        }.andExpect {
            status { is4xxClientError() }
        }
    }

    @ParameterizedTest(name = "Should return message from service with first record")
    @CsvSource("$URL_VEDTAK, 01016600000", "$URL_TP_YTELSER, 14087459887")
    fun `should return message from service with first record`(url: String, expected: String) {
        mockMvc.get("$url&antall=1") {
            headers {
                setBearerAuth(maskinportenValidatorTokenGenerator.generateToken(SCOPE_SAMORDNING, "889640782").serialize())
            }
        }.andExpect {
            jsonPath("$.hendelser[0].identifikator") { value(expected) }
        }.andDo {
            print()
        }
    }

    @ParameterizedTest(name = "Should return message from service with size check")
    @CsvSource("/hendelser/vedtak?tpnr=4000&side=0&antall=5, 3", "$URL_TP_YTELSER&antall=5, 2")
    fun `should return message from service with size check`(url: String, expected: String) {
        mockMvc.get(url) {
            headers {
                setBearerAuth(maskinportenValidatorTokenGenerator.generateToken(SCOPE_SAMORDNING, "889640782").serialize())
            }
        }.andExpect {
            jsonPath("$.hendelser.size()") { value(expected.toInt()) }
        }
    }

    @Test
    fun bad_parameters_return_400() {
        mockMvc.get("/hendelser/vedtak?tpnr=4000&side=-1") {
            headers {
                setBearerAuth(maskinportenValidatorTokenGenerator.generateToken(SCOPE_SAMORDNING, "889640782").serialize())
            }
        }.andDo { print() }
        .andExpect {
            status { isBadRequest() }
        }
    }


    @Test
    fun bad_parameters_return_403() {
        mockMvc.get("/hendelser/vedtak?tpnr=3200") {
            headers {
                setBearerAuth("xyz")
            }
        }.andDo { print() }
            .andExpect {
                status { isUnauthorized() }
            }
    }

    @Test
    fun bad_parameters_return_403_noauth() {
        mockMvc.get("/hendelser/vedtak?tpnr=3200") {
        }.andDo { print() }
            .andExpect {
                status { isUnauthorized() }
            }
    }


    companion object {

        private const val URL_VEDTAK = "/hendelser/vedtak?tpnr=1000"
        private const val URL_TP_YTELSER = "/hendelser/ytelser?tpnr=3010"
    }
}
