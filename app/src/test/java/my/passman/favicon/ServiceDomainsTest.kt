package my.passman.favicon

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class ServiceDomainsTest {
    @ParameterizedTest
    @CsvSource(
        "mail.ru, mail.ru",
        "My Bank (online.mybank.com), online.mybank.com",
        "https://www.example.com/login, example.com",
        "Work VPN vpn.company.co.uk, vpn.company.co.uk",
        "GitHub, github.com",
        "  google  , google.com",
        "Sberbank Online, sberbank.ru",
        "Steam (main), steampowered.com",
        "Госуслуги, gosuslugi.ru",
        "ВКонтакте, vk.com",
        "Jira, atlassian.com",
    )
    fun findsTheDomain(
        name: String,
        domain: String,
    ) {
        assertEquals(domain, ServiceDomains.of(name))
    }

    @ParameterizedTest
    @ValueSource(strings = ["Home WiFi", "Router", "", "   ", "Pin 1.5", "anna@", "Unknown Service"])
    fun noDomain_forNamesThatNameNoKnownService(name: String) {
        assertNull(ServiceDomains.of(name))
    }
}
