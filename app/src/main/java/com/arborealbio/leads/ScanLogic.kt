package com.arborealbio.leads

sealed class ScanChoice {
    data class UseAi(val card: Map<String, String>, val offline: List<CardLine>) : ScanChoice()
    data class UseOffline(val lines: List<CardLine>, val reason: String) : ScanChoice()
}

/**
 * Decides which result to show. Each event returns a choice at most once, or null to keep waiting.
 * Use from one thread only. No Android code, so it can be tested on a computer.
 */
class ScanChooser {
    private var card: Map<String, String>? = null
    private var lines: List<CardLine>? = null
    private var fallback: String? = null
    private var timedOut = false
    private var finished = false

    fun ai(result: Map<String, String>): ScanChoice? {
        if (fallback != null) return null // too late: the offline result was already chosen
        if (result.values.all { it.isBlank() }) return aiFailed("AI found no details")
        card = result
        return decide()
    }

    fun aiFailed(reason: String): ScanChoice? {
        if (card == null && fallback == null) fallback = reason
        return decide()
    }

    fun offline(result: List<CardLine>): ScanChoice? {
        lines = result
        return decide()
    }

    fun timeUp(): ScanChoice? {
        timedOut = true
        if (card == null && fallback == null) fallback = "AI took too long"
        return decide()
    }

    fun skip(): ScanChoice? {
        card = null
        fallback = "chosen by staff"
        return decide()
    }

    private fun decide(): ScanChoice? {
        if (finished) return null
        val ai = card
        val off = lines
        val choice = when {
            // Wait briefly for the offline reading so the two can be compared.
            ai != null && (off != null || timedOut) -> ScanChoice.UseAi(ai, off ?: emptyList())
            ai == null && fallback != null && off != null -> ScanChoice.UseOffline(off, fallback!!)
            else -> null
        }
        if (choice != null) finished = true
        return choice
    }
}

/** Flags a phone or email from the AI that the offline reader did not also see. */
object ScanCheck {
    fun doubts(card: Map<String, String>, offline: List<CardLine>): List<String> {
        val out = ArrayList<String>()
        val phone = Logic.phoneKey(card["phone"] ?: "")
        if (phone.isNotEmpty() && offline.none { line -> line.text.filter { it in '0'..'9' }.contains(phone) }) {
            out.add("PHONE")
        }
        val email = Logic.emailKey(card["email"] ?: "")
        if (email.isNotEmpty() &&
            offline.none { Logic.emailKey(it.text.filter { c -> !c.isWhitespace() }).contains(email) }
        ) {
            out.add("EMAIL")
        }
        return out
    }
}
