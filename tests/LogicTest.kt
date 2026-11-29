import com.arborealbio.leads.Http
import com.arborealbio.leads.Logic

var passed = 0
fun eq(actual: Any?, expected: Any?) { check(actual == expected) { "expected <$expected> got <$actual>" }; passed++ }

fun main() {
    eq(Logic.phoneKey("+91 98765-43210"), "9876543210")
    eq(Logic.phoneKey("09876543210"), "9876543210")
    eq(Logic.phoneKey(""), "")
    eq(Logic.emailKey("  A@B.Com "), "a@b.com")
    eq(Logic.validate("", "9876543210", "", "Hot"), "Enter the visitor's name")
    eq(Logic.validate("A", "", "", "Hot"), "Enter a phone number or an email")
    eq(Logic.validate("A", "123", "", "Hot"), "Check the phone number (one number only)")
    eq(Logic.validate("A", "9876543210 / 9123456780", "", "Hot"), "Check the phone number (one number only)")
    eq(Logic.validate("A", "", "bad@x", "Hot"), "Check the email address")
    eq(Logic.validate("A", "9876543210", "", ""), "Select a priority")
    eq(Logic.validate("राम", "", "r@x.in", "Cold"), null)
    eq(Logic.csvCell("a,\"b\"\nc"), "\"a,\"\"b\"\"\nc\"")
    eq(Logic.csvCell("=1+1"), "\"'=1+1\"")
    eq(Logic.csvCell("+91 98765 43210"), "\"+91 98765 43210\"")
    eq(Logic.csvCell("+SUM(A1)"), "\"'+SUM(A1)\"")
    eq(Logic.csvRow(listOf("a", "")), "\"a\",\"\"\r\n")
    eq(Logic.parseOptions(" Stevia, ,Fibre,Stevia "), listOf("Stevia", "Fibre"))
    eq(Logic.nextVersion(100, 50), 100L)
    eq(Logic.nextVersion(40, 50), 51L)
    eq(Http.validSyncUrl("https://script.google.com/macros/s/abc/exec"), true)
    eq(Http.validSyncUrl("http://script.google.com/macros/s/abc/exec"), false)
    eq(Http.validSyncUrl("https://example.com/exec"), false)
    // A local stand-in that redirects after a POST, as Apps Script does.
    val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
    var received = ""
    var secondMethod = ""
    server.createContext("/exec") { x ->
        received = x.requestBody.readBytes().toString(Charsets.UTF_8)
        x.responseHeaders.add("Location", "/result"); x.sendResponseHeaders(302, -1); x.close()
    }
    server.createContext("/result") { x ->
        secondMethod = x.requestMethod
        val b = "{\"ok\":true}".toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.write(b); x.close()
    }
    server.start()
    val answer = Http.postJson("http://127.0.0.1:${server.address.port}/exec", "{\"name\":\"राम\"}")
    server.stop(0)
    eq(answer, "{\"ok\":true}")
    eq(received, "{\"name\":\"राम\"}")
    eq(secondMethod, "GET")
    println("All $passed checks passed")
}
