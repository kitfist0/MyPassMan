package my.passman.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WifiQrTest {
    @Test
    fun payload_announcesNetworkWithPasswordAsWpa() {
        assertEquals("WIFI:T:WPA;S:Domowe Wi-Fi;P:tajne2026;;", WifiQr.payload("Domowe Wi-Fi", "tajne2026"))
    }

    @Test
    fun payload_announcesNetworkWithoutPasswordAsOpen() {
        assertEquals("WIFI:T:nopass;S:Cafe Guest;;", WifiQr.payload("Cafe Guest", ""))
    }

    @Test
    fun payload_escapesCharactersTheFormatUses() {
        assertEquals(
            """WIFI:T:WPA;S:a\;b\,c\:d;P:p\"q\\r;;""",
            WifiQr.payload("a;b,c:d", """p"q\r"""),
        )
    }

    @Test
    fun payload_keepsNonAsciiAsIs() {
        assertEquals("WIFI:T:WPA;S:Łódź;P:zażółć;;", WifiQr.payload("Łódź", "zażółć"))
    }
}
