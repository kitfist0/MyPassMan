package my.passman.favicon

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

/** One case for each way a domain is found, or refused; the table of known services is data, not logic. */
class ServiceDomainsTest {
    @ParameterizedTest
    @CsvSource(
        // A domain written in the name, in brackets or as a whole address.
        "My Bank (online.mybank.com), online.mybank.com",
        "https://www.example.com/login, example.com",
        // A known service: whatever the case and the spaces around it.
        "'  GitHub  ', github.com",
        // Its name followed by more words: three, two or one of them name it.
        "Bank of America Visa, bankofamerica.com",
        "Crédit Agricole card, credit-agricole.com",
        "Revolut (EUR), revolut.com",
        // In another alphabet.
        "ВКонтакте, vk.com",
    )
    fun findsTheDomain(
        name: String,
        domain: String,
    ) {
        assertEquals(domain, ServiceDomains.of(name))
    }

    @ParameterizedTest
    @ValueSource(strings = ["Home WiFi", "Pin 1.5", ""])
    fun noDomain_forNamesThatNameNoKnownService(name: String) {
        assertNull(ServiceDomains.of(name))
    }

    @ParameterizedTest
    @CsvSource(
        "'  https://www.Example.com/login?next=/ ', example.com",
        "http://user:pass@shop.example.co.uk:8443/cart, shop.example.co.uk",
        "https://дія.укр/, xn--d1a8cua.xn--j1amh",
    )
    fun websiteGivesTheDomain(
        website: String,
        domain: String,
    ) {
        assertEquals(domain, ServiceDomains.fromWebsite(website))
    }

    @ParameterizedTest
    @ValueSource(strings = ["localhost", "../../etc/passwd", "-bad-.com"])
    fun noDomain_forSitesThatAreNotDomains(website: String) {
        assertNull(ServiceDomains.fromWebsite(website))
    }

    @Test
    fun theWebsite_winsOverTheName_andTheNameIsTheFallback() {
        assertEquals("github.example.com", ServiceDomains.of("GitHub", "github.example.com"))
        assertEquals("github.com", ServiceDomains.of("GitHub", ""))
        assertEquals("github.com", ServiceDomains.of("GitHub", "not a site"))
    }
}
