package no.nav.samordning.hendelser

import no.nav.pensjonsamhandling.maskinporten.validation.annotation.EnableMaskinportenValidation
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.kafka.annotation.EnableKafka

@SpringBootApplication
@EnableKafka
@EnableMaskinportenValidation
class Application

fun main(args: Array<String>) {
    runApplication<Application>(*args)
}
