package com.ali.barq.data

object Countries {
    const val CDN = "ZZ"

    private val AR = mapOf(
        "US" to "أمريكا", "DE" to "ألمانيا", "NL" to "هولندا", "GB" to "بريطانيا", "FR" to "فرنسا", "CA" to "كندا",
        "SG" to "سنغافورة", "JP" to "اليابان", "HK" to "هونغ كونغ", "TR" to "تركيا", "RU" to "روسيا", "FI" to "فنلندا",
        "SE" to "السويد", "CH" to "سويسرا", "PL" to "بولندا", "IT" to "إيطاليا", "ES" to "إسبانيا", "AT" to "النمسا",
        "AE" to "الإمارات", "SA" to "السعودية", "QA" to "قطر", "BH" to "البحرين", "KW" to "الكويت", "OM" to "عُمان",
        "IQ" to "العراق", "IR" to "إيران", "JO" to "الأردن", "LB" to "لبنان", "EG" to "مصر", "IL" to "فلسطين المحتلة",
        "KR" to "كوريا الجنوبية", "TW" to "تايوان", "CN" to "الصين", "IN" to "الهند", "AU" to "أستراليا", "BR" to "البرازيل",
        "AR" to "الأرجنتين", "MX" to "المكسيك", "CL" to "تشيلي", "CO" to "كولومبيا", "ZA" to "جنوب أفريقيا", "NG" to "نيجيريا",
        "KZ" to "كازاخستان", "UA" to "أوكرانيا", "RO" to "رومانيا", "BG" to "بلغاريا", "CZ" to "التشيك", "HU" to "المجر",
        "LT" to "ليتوانيا", "LV" to "لاتفيا", "EE" to "إستونيا", "MD" to "مولدوفا", "RS" to "صربيا", "GR" to "اليونان",
        "CY" to "قبرص", "PT" to "البرتغال", "IE" to "أيرلندا", "BE" to "بلجيكا", "LU" to "لوكسمبورغ", "DK" to "الدنمارك",
        "NO" to "النرويج", "IS" to "آيسلندا", "AM" to "أرمينيا", "GE" to "جورجيا", "AZ" to "أذربيجان", "VN" to "فيتنام",
        "TH" to "تايلاند", "MY" to "ماليزيا", "ID" to "إندونيسيا", "PH" to "الفلبين", "PK" to "باكستان", "BD" to "بنغلاديش",
        "NZ" to "نيوزيلندا", "SC" to "سيشل", "PA" to "بنما", "CR" to "كوستاريكا", "SK" to "سلوفاكيا", "SI" to "سلوفينيا",
        "HR" to "كرواتيا", "AL" to "ألبانيا", "MK" to "مقدونيا", "BA" to "البوسنة", "MT" to "مالطا", "BY" to "بيلاروسيا",
        "UZ" to "أوزبكستان", "KG" to "قيرغيزستان", "MA" to "المغرب", "TN" to "تونس", "DZ" to "الجزائر", "KE" to "كينيا",
        "PE" to "البيرو", "VE" to "فنزويلا", "EC" to "الإكوادور", "UY" to "الأوروغواي", "MN" to "منغوليا", "KH" to "كمبوديا",
    )

    private val EN = mapOf(
        "united states" to "US", "usa" to "US", "america" to "US", "germany" to "DE", "netherlands" to "NL", "holland" to "NL",
        "united kingdom" to "GB", "england" to "GB", "london" to "GB", "france" to "FR", "paris" to "FR", "canada" to "CA",
        "singapore" to "SG", "japan" to "JP", "tokyo" to "JP", "hong kong" to "HK", "hongkong" to "HK", "turkey" to "TR",
        "türkiye" to "TR", "russia" to "RU", "moscow" to "RU", "finland" to "FI", "helsinki" to "FI", "sweden" to "SE",
        "switzerland" to "CH", "zurich" to "CH", "poland" to "PL", "warsaw" to "PL", "italy" to "IT", "milan" to "IT", "spain" to "ES",
        "madrid" to "ES", "austria" to "AT", "vienna" to "AT", "emirates" to "AE", "dubai" to "AE", "saudi" to "SA",
        "frankfurt" to "DE", "amsterdam" to "NL", "korea" to "KR", "seoul" to "KR", "taiwan" to "TW", "india" to "IN",
        "australia" to "AU", "sydney" to "AU", "brazil" to "BR", "kazakhstan" to "KZ", "ukraine" to "UA", "romania" to "RO",
        "bulgaria" to "BG", "czech" to "CZ", "hungary" to "HU", "lithuania" to "LT", "latvia" to "LV", "estonia" to "EE",
        "moldova" to "MD", "serbia" to "RS", "greece" to "GR", "cyprus" to "CY", "portugal" to "PT", "ireland" to "IE",
        "belgium" to "BE", "luxembourg" to "LU", "denmark" to "DK", "norway" to "NO", "armenia" to "AM", "georgia" to "GE",
        "vietnam" to "VN", "thailand" to "TH", "malaysia" to "MY", "indonesia" to "ID", "iran" to "IR", "iraq" to "IQ",
        "los angeles" to "US", "new york" to "US", "chicago" to "US", "dallas" to "US", "miami" to "US", "seattle" to "US",
        "san jose" to "US", "ashburn" to "US", "atlanta" to "US", "toronto" to "CA", "montreal" to "CA", "stockholm" to "SE",
    )

    fun nameAr(cc: String): String = when (cc) {
        "" -> "غير محدد"
        CDN -> "عبر شبكة CDN"
        else -> AR[cc] ?: cc
    }

    fun flag(cc: String): String {
        if (cc.length != 2 || cc == CDN) return "🌐"
        val a = Character.toChars(0x1F1E6 + (cc[0].uppercaseChar() - 'A'))
        val b = Character.toChars(0x1F1E6 + (cc[1].uppercaseChar() - 'A'))
        return String(a) + String(b)
    }

    /** Country declared in a server name: flag emoji first, then English country/city names, then [XX]-style codes. */
    fun fromName(name: String): String {
        val cps = name.codePoints().toArray()
        for (i in 0 until cps.size - 1) {
            val a = cps[i]
            val b = cps[i + 1]
            if (a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF) {
                val cc = "" + ('A' + (a - 0x1F1E6)) + ('A' + (b - 0x1F1E6))
                return if (cc == "UN" || cc == "EU") "" else cc
            }
        }
        val lower = name.lowercase()
        for ((k, v) in EN) if (lower.contains(k)) return v
        val m = Regex("(?:^|[\\s\\-_|\\[\\](){}:,.])([A-Z]{2})(?=$|[\\s\\-_|\\[\\](){}:,.])").findAll(name)
        for (r in m) {
            val cc = r.groupValues[1]
            if (AR.containsKey(cc) && cc != "IR") return cc
        }
        return ""
    }

    /** Cloudflare/Fastly/CloudFront-style anycast ranges: the real exit country is unknown until connected. */
    private val CDN_V4 = listOf(
        "104.16.0.0/13", "104.24.0.0/14", "172.64.0.0/13", "162.159.0.0/16", "188.114.96.0/20", "141.101.64.0/18",
        "108.162.192.0/18", "190.93.240.0/20", "198.41.128.0/17", "173.245.48.0/20", "103.21.244.0/22", "103.22.200.0/22",
        "103.31.4.0/22", "197.234.240.0/22", "131.0.72.0/22", "151.101.0.0/16", "199.232.0.0/16",
    ).map { cidr ->
        val ip = ipv4ToLong(cidr.substringBefore('/'))
        val bits = cidr.substringAfter('/').toInt()
        val mask = if (bits == 0) 0L else (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        ip to mask
    }

    fun ipv4ToLong(ip: String): Long {
        val p = ip.split('.')
        if (p.size != 4) return -1
        var r = 0L
        for (x in p) r = (r shl 8) or ((x.toIntOrNull() ?: return -1).toLong() and 0xFF)
        return r
    }

    fun isCdnIp(ip: String): Boolean {
        val v = ipv4ToLong(ip)
        if (v < 0) return false
        return CDN_V4.any { (net, mask) -> (v and mask) == (net and mask) }
    }
}
