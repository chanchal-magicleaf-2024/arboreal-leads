import com.arborealbio.leads.*

private var n = 0
private fun check1(b: Boolean) { check(b) { "check ${n + 1} failed" }; n++ }

fun main() {
    val card = mapOf("name" to "A", "phone" to "+91 98765 43210", "email" to "a@b.example")
    val lines = listOf(CardLine("Mob: +91-98765 43210", 1), CardLine("a @b.example", 1))
    var c = ScanChooser()
    check1(c.ai(card) == null); check1(c.offline(lines) is ScanChoice.UseAi); check1(c.timeUp() == null)
    c = ScanChooser(); check1(c.offline(lines) == null); check1(c.ai(card) is ScanChoice.UseAi)
    c = ScanChooser(); c.offline(lines)
    check1((c.aiFailed("network") as ScanChoice.UseOffline).reason == "network"); check1(c.ai(card) == null)
    c = ScanChooser(); c.offline(lines); check1(c.timeUp() is ScanChoice.UseOffline); check1(c.ai(card) == null)
    c = ScanChooser(); check1(c.timeUp() == null); check1(c.ai(card) == null); check1(c.offline(lines) is ScanChoice.UseOffline)
    c = ScanChooser(); c.ai(card); check1(c.timeUp() is ScanChoice.UseAi)
    c = ScanChooser(); c.ai(card); check1(c.skip() == null); check1(c.offline(lines) is ScanChoice.UseOffline)
    c = ScanChooser(); c.offline(lines); check1(c.ai(mapOf("name" to "")) is ScanChoice.UseOffline)
    check1(ScanCheck.doubts(card, lines).isEmpty())
    check1(ScanCheck.doubts(card, listOf(CardLine("+91-9876543270", 1))) == listOf("PHONE", "EMAIL"))
    check1(ScanCheck.doubts(mapOf("name" to "A"), emptyList()).isEmpty())
    println("All $n scan choice checks passed")
}
