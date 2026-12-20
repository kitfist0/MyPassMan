package my.passman.data

/**
 * The text of a Wi-Fi QR code, as phone cameras read it to join a network:
 * `WIFI:T:WPA;S:<name>;P:<password>;;`.
 */
object WifiQr {
    private val SPECIAL = setOf('\\', ';', ',', ':', '"')

    /**
     * A network with a password is announced as WPA, which covers WPA2 too; one without as open.
     * The record does not keep the security type, and almost every home network today is WPA2.
     */
    fun payload(
        ssid: String,
        password: String,
    ): String =
        buildString {
            append("WIFI:")
            append(if (password.isEmpty()) "T:nopass;" else "T:WPA;")
            append("S:").append(escape(ssid)).append(';')
            if (password.isNotEmpty()) append("P:").append(escape(password)).append(';')
            append(';')
        }

    private fun escape(value: String): String =
        buildString {
            value.forEach { char ->
                if (char in SPECIAL) append('\\')
                append(char)
            }
        }
}
