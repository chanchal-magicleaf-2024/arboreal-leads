package com.arborealbio.leads

/** One line of text read from a card; height is the size of the lettering. */
data class CardLine(val text: String, val height: Int)

/**
 * Best-guess sorting of card text into fields. Plain Kotlin, so it can be tested on a computer.
 * It leaves a field empty when unsure, and staff always check the result.
 */
object CardParser {
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")
    private val PHONE = Regex("\\+?\\(?[0-9][0-9 ().-]{5,}[0-9]")
    private val NOT_PHONE = Regex("(?i)\\b(fax|gst|gstin|cin|pan|pin|fssai|iso|lic)\\b")
    private val MOBILE_LABEL = Regex("(?i)(\\bmob(ile)?\\b|\\bcell\\b|^\\s*m\\s*[:.|-]|मो)")
    private val WEBSITE = Regex("(?i)(www\\.|https?:|\\.(com|in|org|net|co)\\b)")
    private val COMPANY = Regex(
        "(?i)(\\b(pvt|private|ltd|limited|llp|inc|corp|corporation|company|industries|enterprises?|" +
            "foods?|labs?|laboratories|pharma|pharmaceuticals?|nutraceuticals?|nutrition|ingredients|" +
            "exports?|traders?|agro|organics?|biotech|solutions|technologies|healthcare|wellness|group|sweets|" +
            "movers|constructions?|centre|center|caterers|catering|printers|print|stores?|mart|agency|studios?|india)\\b" +
            "|प्राइवेट|लिमिटेड|उद्योग|एंटरप्राइज|ट्रेडर्स|कंस्ट्रक्शन|कैटरिंग|कटरिंग|स्वीट्स)"
    )
    private val DESIGNATION = Regex(
        "(?i)(\\b(manager|director|founder|co-founder|ceo|coo|cto|cfo|cmo|md|president|vp|head|lead|" +
            "executive|officer|engineer|consultant|proprietor|partner|owner|chairman|scientist|" +
            "analyst|specialist|representative|supervisor|coordinator|assistant)\\b" +
            "|प्रबंधक|निदेशक|संस्थापक|अध्यक्ष|प्रोपराइटर|अधिकारी)"
    )
    private val ADDRESS = Regex(
        "(?i)(\\b(road|rd|street|nagar|sector|plot|floor|building|bldg|phase|area|estate|park|marg|" +
            "colony|near|opp|district|dist|india|mumbai|delhi|lucknow|pune|bengaluru|bangalore|" +
            "hyderabad|chennai|kolkata|ahmedabad|noida|gurugram|gurgaon)\\b|मार्ग|नगर|रोड)"
    )
    // Lines describing products or services are not a company, job title or name.
    private val DESCRIPTION = Regex(
        "(?i)(specialist in|manufactur|\\bmfg\\b|suppliers? of|deal(er)?s? in|all (kinds?|types?|work)|available|" +
            "booking|visiting card|business card)"
    )
    // "Pro." before a name means proprietor on many Hindi cards.
    private val PROPRIETOR_PREFIX = Regex("^\\s*प्रो\\s*[.:॰][\\s:.-]*")
    private val EMAIL_GAPS = Regex("\\s*([@_])\\s*")
    private val NAME = Regex("^[\\p{L}\\p{M} .'-]+$")

    private fun digits(s: String) = s.filter { it.isDigit() }

    /** Converts Hindi numerals to 0-9. */
    private fun westernDigits(s: String) =
        s.map { if (it in '०'..'९') ('0' + (it - '०')) else it }.joinToString("")

    private fun email(line: String): String? {
        val joined = EMAIL_GAPS.replace(line, "$1")
        val found = EMAIL.find(joined) ?: return null
        // An address starting with a symbol has probably lost its first part.
        return found.value.takeIf { it.first().isLetterOrDigit() }
    }

    private fun phone(lines: List<CardLine>): String {
        var best = ""
        var bestScore = -1
        for (line in lines) {
            val text = westernDigits(line.text)
            if (NOT_PHONE.containsMatchIn(text)) continue
            // Separators between two numbers on one line.
            for (part in text.split('/', ',', '|', ';')) {
                for (m in PHONE.findAll(part)) {
                    val d = digits(m.value)
                    if (d.length !in 10..13 || d.takeLast(10).toSet().size == 1) continue
                    val last = d.takeLast(10)
                    val prefix = d.dropLast(10)
                    var score = 0
                    if (last[0] in '6'..'9' && prefix in listOf("", "0", "91")) score += 2
                    if (MOBILE_LABEL.containsMatchIn(text)) score += 1
                    if (score > bestScore) { best = m.value.trim().trimStart('(').trim(); bestScore = score }
                }
            }
        }
        return best
    }

    fun parse(input: List<CardLine>): Map<String, String> {
        val lines = input.map { CardLine(it.text.trim(), it.height) }.filter { it.text.isNotEmpty() }
        val email = lines.firstNotNullOfOrNull { email(it.text) } ?: ""
        val text = lines.filter {
            !it.text.contains('@') && !WEBSITE.containsMatchIn(it.text) && !DESCRIPTION.containsMatchIn(it.text)
        }

        val company = text.filter {
            COMPANY.containsMatchIn(it.text) && !DESIGNATION.containsMatchIn(it.text) &&
                // Long lines and lines with long numbers are usually descriptions or addresses.
                it.text.split(' ').size <= 6 && digits(it.text).length < 3
        }.maxByOrNull { it.height }
        val designation = text.firstOrNull { it !== company && DESIGNATION.containsMatchIn(it.text) }

        val names = text.filter {
            it !== company && it !== designation && NAME.matches(it.text) &&
                it.text.split(' ').filter { w -> w.isNotEmpty() }.size in 2..4 &&
                !COMPANY.containsMatchIn(it.text) && !DESIGNATION.containsMatchIn(it.text) &&
                !ADDRESS.containsMatchIn(it.text)
        }
        // A name is usually printed just above the job title; otherwise take the largest lettering.
        val above = designation?.let { d -> lines.getOrNull(lines.indexOfFirst { it === d } - 1) }
        val marked = text.firstOrNull { PROPRIETOR_PREFIX.containsMatchIn(it.text) }
        // Without other clues, guess a Hindi name only if the card has a job title: slogans look like names.
        val guess = names.filter { n -> designation != null || n.text.none { it in '\u0900'..'\u097F' } }
            .maxByOrNull { it.height }
        val name = marked?.let { PROPRIETOR_PREFIX.replace(it.text, "") }
            ?: (names.firstOrNull { it === above } ?: guess)?.text

        return mapOf(
            "name" to (name ?: ""),
            "company" to (company?.text ?: ""),
            "designation" to (designation?.text ?: ""),
            "phone" to phone(lines),
            "email" to email
        )
    }
}
