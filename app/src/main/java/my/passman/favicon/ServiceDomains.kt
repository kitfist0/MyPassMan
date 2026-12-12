package my.passman.favicon

/**
 * Guesses the website of the service a record is for. Records have no address field, so this
 * goes by the name: a domain written in it ("mail.ru", "https://example.com/login"), or the name
 * of a well-known service. Anything else gets no icon rather than a wrong one.
 */
object ServiceDomains {
    private val domainInName = Regex("""(?:^|[\s/@(])((?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,24})(?=$|[\s/:?#)])""")

    fun of(name: String): String? {
        val lowercase = name.trim().lowercase()
        domainInName.find(lowercase)?.let { return it.groupValues[1].removePrefix("www.") }
        KNOWN[normalize(lowercase)]?.let { return it }
        // "Sberbank Online", "Steam (main)": the first word alone often names the service.
        val firstWord = lowercase.split(Regex("""[\s(]+""")).firstOrNull().orEmpty()
        return KNOWN[normalize(firstWord)]
    }

    /** DuckDuckGo's icon for [domain]: only the domain is sent, nothing else from the record. */
    fun iconUrl(domain: String): String = "https://icons.duckduckgo.com/ip3/$domain.ico"

    private fun normalize(text: String) = text.filter { it.isLetterOrDigit() }

    private val KNOWN: Map<String, String> =
        buildMap {
            fun add(
                domain: String,
                vararg names: String,
            ) = names.forEach { put(it, domain) }

            add("google.com", "google", "гугл")
            add("gmail.com", "gmail")
            add("youtube.com", "youtube", "ютуб")
            add("github.com", "github")
            add("gitlab.com", "gitlab")
            add("bitbucket.org", "bitbucket")
            add("stackoverflow.com", "stackoverflow")
            add("yandex.ru", "yandex", "яндекс")
            add("mail.ru", "mailru")
            add("vk.com", "vk", "vkontakte", "вк", "вконтакте")
            add("ok.ru", "odnoklassniki", "одноклассники")
            add("sberbank.ru", "sberbank", "sber", "сбербанк", "сбер")
            add("tbank.ru", "tinkoff", "tbank", "тинькофф", "тбанк")
            add("alfabank.ru", "alfabank", "альфабанк")
            add("vtb.ru", "vtb", "втб")
            add("gosuslugi.ru", "gosuslugi", "госуслуги")
            add("nalog.gov.ru", "nalog", "налог")
            add("ozon.ru", "ozon", "озон")
            add("avito.ru", "avito", "авито")
            add("wildberries.ru", "wildberries", "вайлдберриз")
            add("kinopoisk.ru", "kinopoisk", "кинопоиск")
            add("habr.com", "habr", "хабр")
            add("netflix.com", "netflix")
            add("spotify.com", "spotify")
            add("amazon.com", "amazon")
            add("aliexpress.com", "aliexpress", "алиэкспресс")
            add("ebay.com", "ebay")
            add("paypal.com", "paypal")
            add("telegram.org", "telegram", "телеграм")
            add("whatsapp.com", "whatsapp")
            add("facebook.com", "facebook", "фейсбук")
            add("instagram.com", "instagram", "инстаграм")
            add("x.com", "twitter", "x")
            add("linkedin.com", "linkedin")
            add("reddit.com", "reddit")
            add("discord.com", "discord")
            add("twitch.tv", "twitch")
            add("tiktok.com", "tiktok")
            add("steampowered.com", "steam")
            add("epicgames.com", "epicgames", "epic")
            add("playstation.com", "playstation", "psn")
            add("xbox.com", "xbox")
            add("nintendo.com", "nintendo")
            add("dropbox.com", "dropbox")
            add("slack.com", "slack")
            add("atlassian.com", "jira", "confluence", "atlassian")
            add("trello.com", "trello")
            add("notion.so", "notion")
            add("figma.com", "figma")
            add("zoom.us", "zoom")
            add("microsoft.com", "microsoft")
            add("outlook.com", "outlook", "hotmail")
            add("skype.com", "skype")
            add("apple.com", "apple", "appleid")
            add("icloud.com", "icloud")
            add("adobe.com", "adobe")
            add("booking.com", "booking")
            add("airbnb.com", "airbnb")
            add("uber.com", "uber")
            add("proton.me", "proton", "protonmail")
            add("openai.com", "openai", "chatgpt")
            add("claude.ai", "claude", "anthropic")
        }
}
