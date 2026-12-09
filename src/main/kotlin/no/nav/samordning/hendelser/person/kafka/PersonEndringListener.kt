package no.nav.samordning.hendelser.person.kafka

import com.fasterxml.jackson.annotation.JsonFormat
import no.nav.samordning.hendelser.person.domain.Adresse
import no.nav.samordning.hendelser.person.domain.Meldingskode
import no.nav.samordning.hendelser.person.service.PersonEndringService
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.Logger
import org.slf4j.LoggerFactory.getLogger
import org.slf4j.MDC
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.readValue
import java.time.LocalDate

@Service
class PersonEndringListener(
    private val personEndringService: PersonEndringService,
    private val mapper: ObjectMapper,
)  {

    private val logger: Logger = getLogger(javaClass)

    @KafkaListener(topics = ["\${PERSON_ENDRING_KAFKA_TOPIC}"])
    fun listener(hendelse: String, cr: ConsumerRecord<String, String>, acknowledgment: Acknowledgment) {
        logger.info("*** Innkommende PersonEndringHendelse. Offset: ${cr.offset()}, Partition: ${cr.partition()}, Key: ${cr.key()}")

        val kafkaHendelse = try {
            MDC.put("X-Transaction-Id", mapper.readTree(hendelse)["hendelseId"].asString())
            mapper.readValue<PersonEndringKafkaHendelse>(hendelse)
        } catch (e: Exception) {
            logger.error("Feilet ved deserializering, melding ikke acket, melding: ${e.message}", e)
            return
        }

        try {
            personEndringService.behandle(kafkaHendelse, hendelse)
            acknowledgment.acknowledge()
            logger.info("*** Acket melding ferdig")

        } catch (e: Exception) {
            logger.error("Feilet ved lagre PersonEndring, melding: ${e.message}", e)
            Thread.sleep(3000L) //sleep 3sek..
            throw e
        }

    }

}


data class PersonEndringKafkaHendelse(
    val hendelseId: String,
    val tpNr: List<String>,
    val fnr: String,
    val oldFnr: String? = null,
    val sivilstand: String? = null,
    @field:JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val sivilstandDato: LocalDate? = null,
    @field:JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val dodsdato: LocalDate? = null,
    val adresse: Adresse? = null,
    val meldingsKode: Meldingskode
)
