package my.passman.data.record

/**
 * The text of a Wi-Fi QR code, as phone cameras read it to join a network:
 * `WIFI:T:WPA;S:<name>;P:<password>;;`.
 */
object WifiQr {
    private val SPECIAL = setOf('\\', ';', ',', ':', '"')

    /**
     * A network without a password is announced as open, whatever [security] says. WPA3 is
     * announced as SAE, its handshake, as the WPA3 specification and Android's own codes do.
     */
    fun payload(
        ssid: String,
        password: String,
        security: WifiSecurity = WifiSecurity.WPA,
    ): String =
        buildString {
            append("WIFI:")
            append("T:").append(if (password.isEmpty()) "nopass" else security.qrType).append(';')
            append("S:").append(escape(ssid)).append(';')
            if (password.isNotEmpty()) append("P:").append(escape(password)).append(';')
            append(';')
        }

    private val WifiSecurity.qrType: String
        get() =
            when (this) {
                WifiSecurity.WPA -> "WPA"
                WifiSecurity.WPA3 -> "SAE"
                WifiSecurity.WEP -> "WEP"
            }

    private fun escape(value: String): String =
        buildString {
            value.forEach { char ->
                if (char in SPECIAL) append('\\')
                append(char)
            }
        }
}
