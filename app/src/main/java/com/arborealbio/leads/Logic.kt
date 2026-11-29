package com.arborealbio.leads

/** Plain Kotlin rules with no Android code, so they can be tested on a computer. */
object Logic {
    /** Digits only; the last 10 are compared, so +91 98765 43210 matches 09876543210. */
    fun phoneKey(raw: String): String {
        val d = raw.filter { it in '0'..'9' }
        return if (d.length > 10) d.takeLast(10) else d
    }

    fun emailKey(raw: String): String = raw.trim().lowercase(java.util.Locale.ROOT)

    private val EMAIL = Regex("^[^@\\s,;]+@[^@\\s,;]+\\.[^@\\s,;]+$")

    /** Returns the first problem, or null if the lead can be saved. */
    fun validate(name: String, phone: String, email: String, priority: String): String? {
        if (name.isBlank()) return "Enter the visitor's name"
        if (phone.isBlank() && email.isBlank()) return "Enter a phone number or an email"
        if (phone.isNotBlank() && phone.count { it in '0'..'9' } !in 7..15) return "Check the phone number (one number only)"
        if (email.isNotBlank() && !EMAIL.matches(email.trim())) return "Check the email address"
        if (priority.isBlank()) return "Select a priority"
        return null
    }

    private val PLAIN_PHONE = Regex("^\\+[0-9 ()-]+$")

    /** Quotes a CSV cell and stops typed text from running as a spreadsheet formula. */
    fun csvCell(v: String): String {
        val risky = v.isNotEmpty() && v[0] in "=+-@\t\r" && !PLAIN_PHONE.matches(v)
        val safe = if (risky) "'$v" else v
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    fun csvRow(cells: List<String>): String = cells.joinToString(",") { csvCell(it) } + "\r\n"

    /** A lead's version time must always increase, even if the phone clock is moved back. */
    fun nextVersion(now: Long, previous: Long): Long = if (now > previous) now else previous + 1

    fun parseOptions(text: String): List<String> =
        text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
