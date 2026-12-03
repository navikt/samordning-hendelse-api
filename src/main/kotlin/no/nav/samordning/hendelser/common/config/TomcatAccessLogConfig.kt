package no.nav.samordning.hendelser.common.config

import ch.qos.logback.access.tomcat.LogbackValve
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.stereotype.Component

@Component
class TomcatAccessLogConfig : WebServerFactoryCustomizer<TomcatServletWebServerFactory> {
    override fun customize(factory: TomcatServletWebServerFactory) {
        factory.addEngineValves(
            LogbackValve().apply {
                name = "Logback Access"
                filename = "logback-access.xml"
            }
        )
    }
}
