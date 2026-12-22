package app.expenser.domain

/** Makes something readable out of what a bank writes for a shop, and recognises the same shop again. */
object Merchant {
    /** Between two texts of the same line. Statements with columns of a fixed width have such gaps too. */
    const val GAP = "   "

    /** "POS PURCHASE   TIM HORTONS #1234 MONTREAL QC" becomes "Tim Hortons". */
    fun name(text: String): String {
        val parts = text.replace(CODE, "").split(WIDE).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        // To whom money was sent stands in the second part.
        if (isToSomeone(text)) return case(parts.joinToString(" ").split(' ').filterNot(::isNumber).joinToString(" ")).ifEmpty { text.trim() }
        return parts.firstNotNullOfOrNull { part -> clean(part).takeIf { it.isNotEmpty() } }?.let(::case) ?: case(parts.joinToString(" "))
    }

    /** The same for every way of writing one shop: lower case, no accents, no signs. */
    fun key(text: String): String {
        val words = words(name(text))
        return words.filterNot { it in FILLERS }.ifEmpty { words }.joinToString(" ")
    }

    /** Whether two keys are probably the same shop: banks cut names off and add places to them. */
    fun areAlike(a: String, b: String): Boolean {
        if (a == b) return true
        val (short, long) = if (a.length < b.length) a to b else b to a
        return short.length >= 4 && long.startsWith("$short ") || short.length >= 12 && long.startsWith(short)
    }

    /** Money sent to or received from a person, which can well be spending. */
    fun isToSomeone(text: String): Boolean = CsvFile.plain(text).let { t -> E_TRANSFER.containsMatchIn(t) }

    /** Money that moves between the user's own accounts, or pays a card whose purchases are entries already. */
    fun isTransfer(text: String): Boolean {
        val t = CsvFile.plain(text)
        return isCardPayment(t) || TRANSFER.containsMatchIn(t) && !E_TRANSFER.containsMatchIn(t) && !WAGES.containsMatchIn(t)
    }

    fun isPay(text: String): Boolean = WAGES.containsMatchIn(CsvFile.plain(text))

    /** On a card this is what was paid back to it, but a bank account can have a bill under this name. */
    internal fun isOnlyPayment(text: String): Boolean = ONLY_PAYMENT.containsMatchIn(CsvFile.plain(text))

    internal fun isCardPayment(text: String): Boolean = CARD_PAYMENT.containsMatchIn(CsvFile.plain(text))

    /** The starter category that a shop usually belongs to, or null. */
    fun usualCategory(key: String, kind: Kind): String? {
        val text = " $key "
        return (if (kind == Kind.EXPENSE) SHOPS else INCOME)
            .flatMap { (category, names) -> names.filter { if (it.endsWith('*')) " ${it.dropLast(1)}" in text else " $it " in text }.map { it.length to category } }
            // "uber eats" says more than "uber".
            .maxByOrNull { it.first }?.second
    }

    private fun clean(part: String): String {
        var words = beforeOrAfterStar(part).split(' ', '_').map { it.trim('/', ',', '.', '-', ':', ';', '*') }.filter { it.isNotEmpty() }
        // How it was paid comes first, sometimes with a number.
        val paid = words.takeWhile { CsvFile.plain(it) in BANK_WORDS }.size
        if (paid > 0) words = words.drop(paid).dropWhile { isNumber(it) }
        var hasPlace = false
        while (words.size > 1 && CsvFile.plain(words.last()) in PROVINCES) { words = words.dropLast(1); hasPlace = true }
        val named = words.filterIndexed { i, w -> !isNumber(w) && (i == 0 || w.none { it.isDigit() || it == '#' }) }
        hasPlace = hasPlace || named.size < words.size
        words = named.map { it.replace(WEB, "") }.filter { it.isNotEmpty() }
        if (hasPlace) {
            val plain = words.joinToString(" ") { CsvFile.plain(it) }
            val city = CITIES.filter { plain.endsWith(" $it") }.maxByOrNull { it.length }
            if (city != null) words = words.dropLast(city.count { it == ' ' } + 1)
        }
        while (words.size > 1 && CsvFile.plain(words.last()) in LAST_WORDS) words = words.dropLast(1)
        if (words.firstOrNull()?.startsWith("amzn", ignoreCase = true) == true) return "Amazon"
        return words.joinToString(" ")
    }

    /** A company that handles payments writes its own name first, a shop writes a number of its own after the star. */
    private fun beforeOrAfterStar(part: String): String {
        val star = part.indexOf('*')
        if (star <= 0) return part
        val before = part.take(star).trim()
        val after = part.drop(star + 1).trim()
        return when {
            CsvFile.plain(before) in PROCESSORS && after.any { it.isLetter() } -> after
            after.isNotEmpty() && after.all { it.isLetter() || it == ' ' } -> "$before $after"
            else -> before
        }
    }

    private fun isNumber(word: String) = word.any { it.isDigit() } && word.none { it.isLetter() }

    /** Capitals only for the first letters, unless the text was not in capitals to begin with. */
    private fun case(text: String): String = if (text.any { it.isLowerCase() }) text else text.split(' ').joinToString(" ") { word ->
        val lower = word.lowercase()
        when {
            lower in ABBREVIATIONS || word.length <= 3 && word.none { it in "AEIOUYÉÈ" } -> word
            lower.length > 2 && lower[1] == '\'' -> lower.take(2).uppercase() + lower.drop(2).replaceFirstChar(Char::uppercase)
            lower.startsWith("mc") && lower.length > 5 -> "Mc" + lower.drop(2).replaceFirstChar(Char::uppercase)
            else -> lower.split('-').joinToString("-") { it.replaceFirstChar(Char::uppercase) }
        }
    }

    private fun words(text: String): List<String> =
        CsvFile.plain(text).replace("'", "").replace("’", "").split(NOT_A_WORD).filter { it.isNotEmpty() }

    private val WIDE = Regex("\\s{3,}|\\t")
    private val CODE = Regex("^\\[[A-Z]{2}]\\s*")
    private val WEB = Regex("^www\\.|\\.(com|ca|net|org)(/.*)?$", RegexOption.IGNORE_CASE)
    private val NOT_A_WORD = Regex("[^\\p{L}\\p{N}&]+")
    private val E_TRANSFER = Regex("\\be-?\\s?-?transfer|e-?virement|virement (par )?interac|interac.*(transfer|virement)|electronic funds transfer|transfert electronique de fonds")
    private val TRANSFER = Regex("\\b(transfer|transfers|transfert|tfr|trsf|trf|xfer|virement|vir)\\b|\\b(visa|mastercard|amex|american express|credit card|carte de credit)\\b.*\\b(payment|paiement|pmt|pymt|bill pay|loc pay)\\b|\\b(payment|paiement|pmt|pymt|bill pay|loc pay)\\b.*\\b(visa|mastercard|amex|american express|credit card|carte de credit)\\b")
    private val CARD_PAYMENT = Regex("\\b(payment|paiement|pmt)\\b.*\\b(thank|thanks|merci|received|recu)\\b|\\bthank you\\b.*\\bpayment\\b|\\bmerci\\b.*\\bpaiement\\b")
    private val ONLY_PAYMENT = Regex("^(payment|paiement)$|^payment from[ -]*\\*")
    private val WAGES = Regex("\\b(payroll|paie|salary|salaire|wages)\\b")

    private val PROCESSORS = setOf("sq", "tst", "sp", "paypal", "pp", "google", "sumup", "zettle", "izettle", "ls", "dd", "stripe", "ext", "py")
    private val BANK_WORDS = setOf(
        "pos", "idp", "opos", "fpos", "apos", "point", "of", "sale", "purchase", "achat", "retail", "contactless", "interac", "debit", "visa", "mastercard",
        "sans", "contact", "au", "par", "carte", "preauthorized", "pre-authorized", "preautorise", "preautorisee", "pre-autorise", "paiement", "facture", "bill", "payment", "misc",
        "direct", "deposit", "withdrawal", "electronic", "funds", "internet", "banking", "branch", "transaction", "", "-", "–",
    )
    private val FILLERS = setOf("inc", "ltd", "ltee", "enr", "co", "the", "le", "la", "les", "store", "magasin", "www", "com", "ca")
    /** Of a company, or of a bill that was paid to it. */
    private val LAST_WORDS = setOf("inc", "ltd", "ltee", "bill", "payment", "pmt", "paiement", "facture")
    private val PROVINCES = setOf("qc", "on", "bc", "ab", "mb", "sk", "ns", "nb", "nl", "pe", "pei", "yt", "nt", "nu", "ca", "can", "canada", "cdn")
    private val CITIES = setOf(
        "montreal", "quebec", "laval", "gatineau", "longueuil", "sherbrooke", "levis", "trois-rivieres", "terrebonne", "brossard", "repentigny", "saguenay", "drummondville",
        "saint-jerome", "st-jerome", "granby", "blainville", "mirabel", "boucherville", "st-laurent", "saint-laurent", "verdun", "lasalle", "dorval", "pointe-claire",
        "toronto", "ottawa", "mississauga", "brampton", "hamilton", "london", "markham", "vaughan", "kitchener", "windsor", "richmond hill", "oakville", "burlington", "oshawa",
        "barrie", "guelph", "kingston", "waterloo", "cambridge", "whitby", "ajax", "sudbury", "etobicoke", "scarborough", "north york",
        "vancouver", "surrey", "burnaby", "richmond", "victoria", "kelowna", "coquitlam", "langley", "nanaimo", "abbotsford",
        "calgary", "edmonton", "red deer", "lethbridge", "winnipeg", "regina", "saskatoon", "halifax", "dartmouth", "moncton", "fredericton", "saint john", "st. john's", "charlottetown",
    )
    private val ABBREVIATIONS = setOf("iga", "saq", "lcbo", "stm", "ttc", "bmo", "rbc", "cibc", "bc", "ikea", "h&m", "a&w", "usa", "ats", "aaa", "caa", "sqdc", "bmw", "cvs", "ibm", "ups", "saaq")

    // Only shops that are clearly one thing. The user's own choices come before these.
    private val SHOPS = listOf(
        "groceries" to listOf(
            "iga", "metro", "provigo", "maxi", "super c", "loblaw*", "sobeys", "safeway", "no frills", "food basics", "freshco", "superstore", "save on foods", "farm boy", "adonis",
            "costco", "zehrs", "fortinos", "longos", "independent grocer", "valu mart", "co op", "whole foods", "rachelle bery", "avril", "epicerie", "grocery", "groceries", "supermarche",
            "supermarket", "fruiterie", "boucherie", "boulangerie", "bakery", "fromagerie", "bulk barn", "t&t", "thrifty foods", "mayrand", "marche",
        ),
        "restaurants" to listOf(
            "restaurant*", "resto*", "mcdonald*", "subway", "a&w", "burger*", "wendys", "kfc", "harveys", "pizz*", "sushi*", "grill*", "bistro*", "brasserie", "taverne", "pub", "bar", "poulet*",
            "st hubert", "uber eats", "ubereats", "doordash", "skipthedishes", "skip the dishes", "domino*", "boston pizza", "cage", "dairy queen", "popeyes", "taco bell", "chipotle", "thai*", "pho",
            "ramen*", "shawarma*", "swiss chalet", "the keg", "keg", "cora", "tacos", "poutine*", "rotisserie", "cantine", "diner",
        ),
        "coffee" to listOf("tim hortons", "starbucks", "second cup", "cafe*", "coffee*", "van houtte", "presse cafe", "brulerie", "espresso*"),
        "fuel" to listOf(
            "petro canada", "petro can", "esso", "shell", "ultramar", "irving", "husky", "chevron", "mobil", "couche tard", "circle k", "harnois", "sonic", "crevier", "pioneer", "canadian tire gas*",
            "costco gas", "costco essence", "essence", "gas bar", "olco", "co op gas", "eko", "macewen",
        ),
        "transit" to listOf("stm", "opus", "presto", "ttc", "translink", "oc transpo", "via rail", "exo", "rtl", "stl", "rtc", "go transit", "artm", "compass", "bixi", "orleans express"),
        "transport" to listOf("uber", "lyft", "taxi*", "communauto", "eva", "turo", "enterprise", "hertz", "avis", "saaq", "garage", "midas", "mr lube", "monsieur muffler", "kal tire", "caa"),
        "parking" to listOf("parking", "stationnement*", "impark", "paybyphone", "indigo park*", "green p", "park indigo", "agence de mobilite durable"),
        "housing" to listOf("rent", "loyer", "mortgage", "hypotheque", "condo*", "property tax*", "taxes municipales"),
        "utilities" to listOf(
            "hydro*", "bell", "rogers", "telus", "videotron", "fido", "koodo", "virgin plus", "fizz", "enbridge", "energir", "public mobile", "freedom mobile", "shaw", "cogeco", "toronto hydro",
            "enmax", "epcor", "fortisbc", "lucky mobile", "chatr", "sasktel", "eastlink", "ebox", "oxio", "teksavvy",
        ),
        "health" to listOf(
            "pharma*", "shoppers drug mart", "jean coutu", "familiprix", "uniprix", "brunet", "rexall", "london drugs", "proxim", "dent*", "clinique", "clinic", "optom*", "opto*", "physio*", "hopital", "hospital",
            "medical*", "massotherap*", "psycholog*", "lunetterie", "biron", "dynacare", "lifelabs", "gym", "econofitness", "energie cardio", "goodlife", "ymca", "nautilus",
        ),
        "entertainment" to listOf(
            "cineplex", "cinema*", "guzzo", "landmark", "steam", "steampowered", "steamgames", "playstation", "xbox", "nintendo", "ticketmaster", "evenko", "theatre", "musee", "museum", "bowling", "eventbrite", "sepaq",
            "parks canada", "parcs canada", "place des arts", "loto*", "olg",
        ),
        "subscriptions" to listOf(
            "netflix", "spotify", "disney*", "crave", "apple", "google", "youtube*", "amazon prime", "prime video", "adobe", "microsoft", "openai", "chatgpt", "claude", "anthropic", "audible", "icloud", "dropbox",
            "patreon", "illico", "club illico", "tou tv", "la presse", "le devoir", "new york times", "globe and mail", "duolingo", "github", "nordvpn", "paramount*", "dazn", "deezer", "tidal", "linkedin",
        ),
        "shopping" to listOf(
            "amazon", "amzn*", "walmart", "wal mart", "canadian tire", "winners", "homesense", "marshalls", "dollarama", "best buy", "ikea", "home depot", "rona", "reno depot", "lowes", "simons", "hudsons bay",
            "la baie", "sport chek", "sports experts", "decathlon", "etsy", "ebay", "old navy", "gap", "h&m", "zara", "uniqlo", "sephora", "indigo", "chapters", "renaud bray", "archambault", "staples", "bureau en gros",
            "giant tiger", "tigre geant", "aliexpress", "temu", "shein", "mec", "la cordee", "canac", "structube", "wayfair", "the source", "ardene", "lululemon", "patrick morin", "bmr", "michaels", "value village",
            "village des valeurs", "toys*", "dollar tree", "hart", "aubainerie", "saq", "lcbo", "sqdc", "beer store",
        ),
    )
    private val INCOME = listOf(
        "pay" to listOf("payroll", "pay", "paie", "salary", "salaire", "wages"),
        "other_income" to listOf("interest", "interet*", "cashback", "cash back", "remise*", "dividend*", "dividende*", "gst*", "tps*", "canada*", "refund", "remboursement", "revenu quebec", "gouv*"),
    )
}
