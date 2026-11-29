import com.arborealbio.leads.CardLine
import com.arborealbio.leads.CardParser

private fun card(vararg l: Pair<String, Int>) = CardParser.parse(l.map { CardLine(it.first, it.second) })
private var n = 0
private fun eq(a: Any?, b: Any?) { check(a == b) { "expected <$b> got <$a>" }; n++ }

fun main() {
    // Invented sample cards.
    var r = card("Sunrise Foods Pvt. Ltd." to 40, "Ravi Kumar" to 30, "Senior Manager - Purchase" to 20,
        "Mob: +91 98765 43210 / 91234 56780" to 18, "ravi.kumar@sunrise.example" to 18,
        "www.sunrise.example" to 18, "Plot 12, Industrial Area, Lucknow 226001" to 16)
    eq(r["name"], "Ravi Kumar"); eq(r["company"], "Sunrise Foods Pvt. Ltd.")
    eq(r["designation"], "Senior Manager - Purchase"); eq(r["phone"], "+91 98765 43210")
    eq(r["email"], "ravi.kumar@sunrise.example")
    r = card("GREENLEAF NUTRITION" to 44, "ANITA SHARMA" to 34, "Founder & CEO" to 20,
        "Fax: 0522 4000001" to 16, "Tel: 0522-4000000" to 16, "M: 9876501234" to 16)
    eq(r["name"], "ANITA SHARMA"); eq(r["company"], "GREENLEAF NUTRITION"); eq(r["phone"], "9876501234")
    r = card("राम कुमार" to 30, "प्रबंधक" to 20, "मो. ९८७६५४३२१०" to 18)
    eq(r["name"], "राम कुमार"); eq(r["designation"], "प्रबंधक"); eq(r["phone"], "9876543210")
    r = card("GSTIN 09ABCDE1234F1Z5" to 12, "PIN 226001" to 12)
    eq(r["phone"], ""); eq(r["name"], ""); eq(r["email"], "")
    println("All $n card checks passed")
}
