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
            "exports?|traders?|agro|organics?|biotech|solutions|technologies|healthcare|wellness|group)\\b" +
            "|प्राइवेट|लिमिटेड|उद्योग|एंटरप्राइज|ट्रेडर्स)"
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
    private val NAME = Regex("^[\\p{L}\\p{M} .'-]+$")

    private fun digits(s: String) = s.filter { it.isDigit() }

    /** Converts Hindi numerals to 0-9. */
    private fun westernDigits(s: String) =
        s.map { if (it in '०'..'९') ('0' + (it - '०')) else it }.joinToString("")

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
                    if (d.length !in 10..13) continue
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
        val email = lines.firstNotNullOfOrNull { EMAIL.find(it.text)?.value } ?: ""
        val text = lines.filter { !it.text.contains('@') && !WEBSITE.containsMatchIn(it.text) }

        val company = text.filter { COMPANY.containsMatchIn(it.text) && !DESIGNATION.containsMatchIn(it.text) }
            .maxByOrNull { it.height }
        val designation = text.firstOrNull { it !== company && DESIGNATION.containsMatchIn(it.text) }

        val names = text.filter {
            it !== company && it !== designation && NAME.matches(it.text) &&
                it.text.split(' ').filter { w -> w.isNotEmpty() }.size in 2..4 &&
                !COMPANY.containsMatchIn(it.text) && !DESIGNATION.containsMatchIn(it.text) &&
                !ADDRESS.containsMatchIn(it.text)
        }
        // A name is usually printed just above the job title; otherwise take the largest lettering.
        val above = designation?.let { d -> lines.getOrNull(lines.indexOfFirst { it === d } - 1) }
        val name = names.firstOrNull { it === above } ?: names.maxByOrNull { it.height }

        return mapOf(
            "name" to (name?.text ?: ""),
            "company" to (company?.text ?: ""),
            "designation" to (designation?.text ?: ""),
            "phone" to phone(lines),
            "email" to email
        )
    }
}
