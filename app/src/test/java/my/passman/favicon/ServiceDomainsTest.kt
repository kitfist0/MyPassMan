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
        "HSBC Premier, hsbc.com",
        "Bank of America Visa, bankofamerica.com",
        "Capital One, capitalone.com",
        "Crédit Agricole card, credit-agricole.com",
        "ING account, ing.com",
        "Revolut (EUR), revolut.com",
        "Steam (main), steampowered.com",
        "Госуслуги, gosuslugi.ru",
        "ВКонтакте, vk.com",
        "Jira, atlassian.com",
        "Yahoo Mail, yahoo.com",
        "Tutanota, tuta.com",
        "Bluesky, bsky.app",
        "Facebook Messenger, messenger.com",
        "Signal (backup PIN), signal.org",
    )
    fun findsTheDomain(
        name: String,
        domain: String,
    ) {
        assertEquals(domain, ServiceDomains.of(name))
    }

    @ParameterizedTest
    @ValueSource(strings = ["Home WiFi", "Router", "", "   ", "Pin 1.5", "anna@", "Unknown Service", "DB admin"])
    fun noDomain_forNamesThatNameNoKnownService(name: String) {
        assertNull(ServiceDomains.of(name))
    }

    @ParameterizedTest
    @CsvSource(
        "example.com, example.com",
        "  https://www.Example.com/login?next=/ , example.com",
        "http://user:pass@shop.example.co.uk:8443/cart, shop.example.co.uk",
        "accounts.google.com/signin, accounts.google.com",
        "госуслуги.рф, xn--c1aapkosapc.xn--p1ai",
        "https://дія.укр/, xn--d1a8cua.xn--j1amh",
    )
    fun websiteGivesTheDomain(
        website: String,
        domain: String,
    ) {
        assertEquals(domain, ServiceDomains.fromWebsite(website))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "localhost", "not a site", "example", "../../etc/passwd", "exa mple.com", "-bad-.com"])
    fun noDomain_forSitesThatAreNotDomains(website: String) {
        assertNull(ServiceDomains.fromWebsite(website))
    }

    @org.junit.jupiter.api.Test
    fun theWebsite_winsOverTheName_andTheNameIsTheFallback() {
        assertEquals("github.example.com", ServiceDomains.of("GitHub", "github.example.com"))
        assertEquals("github.com", ServiceDomains.of("GitHub", ""))
        assertEquals("github.com", ServiceDomains.of("GitHub", "not a site"))
    }
}
