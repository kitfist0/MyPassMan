package my.passman.favicon

import java.net.IDN

/**
 * Finds the domain of the service a record is for: from its site when the user gave one, else a
 * guess from its name, a domain written in it ("mail.ru") or the name of a well-known service.
 * Anything else gets no icon rather than a wrong one.
 */
object ServiceDomains {
    private const val MAX_DOMAIN_LENGTH = 253

    /** The most words a known service's name takes ("Bank of America"). */
    private const val MAX_NAME_WORDS = 3

    /** Labels of letters, digits and inner hyphens: nothing that could change the icon request. */
    private val SAFE_DOMAIN = Regex("""(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+(?:[a-z]{2,24}|xn--[a-z0-9-]+)""")

    private val domainInName = Regex("""(?:^|[\s/@(])((?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,24})(?=$|[\s/:?#)])""")

    /**
     * The domain of the record's [website] when set, else a guess from its [name] (see [of]).
     * Only the domain ever leaves the device, so a path or login typed into the site stays here.
     */
    fun of(
        name: String,
        website: String,
    ): String? = fromWebsite(website) ?: of(name)

    /** "https://www.Example.com/login" → "example.com"; "госуслуги.рф" → its punycode. */
    fun fromWebsite(website: String): String? {
        val text = website.trim().lowercase()
        if (text.isEmpty()) return null
        val host =
            text
                .substringAfter("://")
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
                .substringBefore(':')
                .removePrefix("www.")
        val ascii = runCatching { IDN.toASCII(host).lowercase() }.getOrNull() ?: return null
        return ascii.takeIf { it.length <= MAX_DOMAIN_LENGTH && SAFE_DOMAIN.matches(it) }
    }

    fun of(name: String): String? {
        val lowercase = name.trim().lowercase()
        domainInName.find(lowercase)?.let { return it.groupValues[1].removePrefix("www.") }
        KNOWN[normalize(lowercase)]?.let { return it }
        // "Bank of America Visa", "Credit Agricole card", "Steam (main)": the first few words, or the
        // first alone, often name the service.
        val words = lowercase.split(Regex("""[\s(]+""")).filter { it.isNotEmpty() }
        return (MAX_NAME_WORDS downTo 1).firstNotNullOfOrNull { count ->
            words.takeIf { it.size >= count }?.let { KNOWN[normalize(it.take(count).joinToString(""))] }
        }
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
            add("hsbc.com", "hsbc")
            add("citi.com", "citi", "citibank")
            add("chase.com", "chase", "jpmorganchase")
            add("bankofamerica.com", "bankofamerica", "bofa")
            add("wellsfargo.com", "wellsfargo")
            add("capitalone.com", "capitalone")
            add("americanexpress.com", "americanexpress", "amex")
            add("barclays.co.uk", "barclays")
            add("lloydsbank.com", "lloyds", "lloydsbank")
            add("natwest.com", "natwest")
            add("sc.com", "standardchartered")
            add("db.com", "deutschebank")
            add("commerzbank.de", "commerzbank")
            add("ing.com", "ing", "ingbank")
            add("santander.com", "santander")
            add("bnpparibas.com", "bnpparibas", "bnp")
            add("societegenerale.com", "societegenerale", "sociétégénérale")
            add("credit-agricole.com", "creditagricole", "créditagricole")
            add("unicredit.eu", "unicredit")
            add("ubs.com", "ubs")
            add("revolut.com", "revolut")
            add("wise.com", "wise", "transferwise")
            add("monzo.com", "monzo")
            add("n26.com", "n26")
            add("bunq.com", "bunq")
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
            add("pinterest.com", "pinterest")
            add("snapchat.com", "snapchat")
            add("tumblr.com", "tumblr")
            add("bsky.app", "bluesky", "bsky")
            add("joinmastodon.org", "mastodon")
            add("quora.com", "quora")
            add("medium.com", "medium")
            add("vimeo.com", "vimeo")
            add("flickr.com", "flickr")
            add("messenger.com", "messenger", "facebookmessenger")
            add("signal.org", "signal")
            add("wechat.com", "wechat")
            add("weibo.com", "weibo")
            add("tinder.com", "tinder")
            add("bumble.com", "bumble")
            add("badoo.com", "badoo")
            add("meetup.com", "meetup")
            add("dribbble.com", "dribbble")
            add("deviantart.com", "deviantart")
            add("goodreads.com", "goodreads")
            add("strava.com", "strava")
            add("soundcloud.com", "soundcloud")
            add("xing.com", "xing")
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
            add("yahoo.com", "yahoo", "yahoomail")
            add("aol.com", "aol")
            add("zoho.com", "zoho", "zohomail")
            add("gmx.com", "gmx")
            add("web.de", "webde")
            add("tuta.com", "tuta", "tutanota")
            add("fastmail.com", "fastmail")
            add("mailbox.org", "mailboxorg")
            add("posteo.de", "posteo")
            add("startmail.com", "startmail")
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
