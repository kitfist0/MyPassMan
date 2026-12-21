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
    fun payload_announcesWpa3AsSae() {
        assertEquals("WIFI:T:SAE;S:Biuro;P:tajne2026;;", WifiQr.payload("Biuro", "tajne2026", WifiSecurity.WPA3))
    }

    @Test
    fun payload_announcesWep() {
        assertEquals("WIFI:T:WEP;S:Stary router;P:12345;;", WifiQr.payload("Stary router", "12345", WifiSecurity.WEP))
    }

    @Test
    fun payload_withoutPassword_isOpenWhateverTheSecurity() {
        assertEquals("WIFI:T:nopass;S:Cafe Guest;;", WifiQr.payload("Cafe Guest", "", WifiSecurity.WPA3))
    }

    @Test
    fun payload_saysOnlyAHiddenNetworkIsHidden() {
        assertEquals("WIFI:T:WPA;S:Domowe;P:tajne2026;H:true;;", WifiQr.payload("Domowe", "tajne2026", hidden = true))
        assertEquals("WIFI:T:nopass;S:Domowe;H:true;;", WifiQr.payload("Domowe", "", hidden = true))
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
