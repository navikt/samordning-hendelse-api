package no.nav.samordning.hendelser.person.service

import no.nav.samordning.hendelser.person.kafka.PersonEndringKafkaHendelse
import no.nav.samordning.hendelser.person.repository.PersonEndring
import no.nav.samordning.hendelser.person.repository.PersonEndringRepository
import no.nav.samordning.hendelser.person.repository.PersonHendelse
import no.nav.samordning.hendelser.person.repository.PersonHendelseRepository
import no.nav.samordning.hendelser.person.sporingslogg.SporingsloggProducer
import org.slf4j.LoggerFactory.getLogger
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class PersonEndringService(
    private val personEndringRepository: PersonEndringRepository,
    private val personHendelseRepository: PersonHendelseRepository,
    private val sporingsloggProducer: SporingsloggProducer,
) {
    private val logger = getLogger(javaClass)

    @Transactional
    fun behandle(kafkaHendelse: PersonEndringKafkaHendelse, hendelse: String) {
        if (personHendelseRepository.existsByHendelseIdAndMeldingskode(kafkaHendelse.hendelseId, kafkaHendelse.meldingsKode)) {
            logger.info("PersonEndringHendelse med hendelseId: ${kafkaHendelse.hendelseId} allerede lagret, ignorerer melding.")
            return
        }

        val personEndringHendelser = kafkaHendelse.tpNr.map { tpNr ->
            PersonEndring(
                id = 0,
                tpnr = tpNr,
                fnr = kafkaHendelse.fnr,
                fnrGammelt = kafkaHendelse.oldFnr,
                sivilstand = kafkaHendelse.sivilstand,
                sivilstandDato = kafkaHendelse.sivilstandDato,
                doedsdato = kafkaHendelse.dodsdato,
                adresse = kafkaHendelse.adresse,
                meldingskode = kafkaHendelse.meldingsKode,
                hendelseId = kafkaHendelse.hendelseId
            )
        }

        val personEndring = personEndringRepository.saveAllAndFlush(personEndringHendelser)
        val entity = personEndring.first()
        personHendelseRepository.saveAndFlush(PersonHendelse(entity.hendelseId, entity.meldingskode))
        logger.info("Lagret med hendelseId: ${entity.hendelseId}, meldingskode: ${entity.meldingskode},  tpnr: ${entity.tpnr}.")

        logger.debug("Sender hendelse til SporingsloggProducer")
        sporingsloggProducer.sendHendelse(personEndringHendelser, hendelse)
    }
}
