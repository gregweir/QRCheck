package com.tartanleaf.qrcheck

import org.junit.Assert.*
import org.junit.Test

class PayloadTest {
    @Test fun cleanHttpsIsInformationalAndKeepsExactText() {
        val text = "HTTPS://Example.com/guide?topic=radio#page"
        val report = Payload.inspect(text)
        assertEquals(text, report.raw)
        assertEquals(Kind.WEB, report.kind)
        assertEquals(setOf("https", "redirects", "clean"), report.ids())
        assertEquals("https://example.com/guide?topic=radio#page", (report.action as Handoff.Web).uri)
    }

    @Test fun inventoriesTrackingWithoutHidingQueryOrFlaggingHostnameSubstrings() {
        val url = "https://bit.ly.example.org/?%75tm_source=poster&FBCLID=123&gclid=x&topic=radio"
        val report = Payload.inspect(url)
        assertFalse("shortener" in report.ids())
        assertEquals("utm_source, FBCLID, gclid", report.findings.first { it.id == "tracking" }.detail)
        assertEquals(url, report.raw)
        assertFalse("clean" in report.ids())
    }

    @Test fun shortenersSuspiciousEndingsAndUnencryptedLinksAreExplained() {
        assertTrue("shortener" in Payload.inspect("http://www.tinyurl.com/abc").ids())
        assertTrue(Payload.inspect("http://poster.zip/").ids().containsAll(listOf("tld", "http", "redirects")))
        assertEquals(Severity.CAUTION, Payload.inspect("https://example.top/").findings.first().severity)
        assertTrue("idn" in Payload.inspect("https://example.cоm/").ids())
    }

    @Test fun flagsPunycodeMixedScriptsAndRawIpAddresses() {
        val ascii = Payload.inspect("https://xn--pple-43d.com/")
        assertEquals("xn--pple-43d.com", ascii.facts.single().value)
        assertTrue("idn" in ascii.ids())
        assertTrue("idn" in Payload.inspect("https://pаypal.example/").ids())
        assertTrue("ip" in Payload.inspect("http://192.0.2.1/").ids())
        assertTrue("ip" in Payload.inspect("http://[2001:db8::1]/").ids())
        assertNull(Payload.inspect("https://127.1/").action)
    }

    @Test fun rejectsAmbiguousWebAuthoritiesAndUnknownSchemes() {
        for (raw in listOf("https://example.com@other.test/", "https://example.com\\@other.test/",
            "https://good.test%2f.evil.test/", "https:///no-host", "https://example.test:99999/",
            "javascript:alert(1)", "intent://open", "file:///sdcard/example")) {
            assertNull(raw, Payload.inspect(raw).action)
        }
    }

    @Test fun textContactsAndBareDomainsAreCopyOnly() {
        assertEquals(Kind.TEXT, Payload.inspect("free text\n ").kind)
        assertNull(Payload.inspect("example.org").action)
        for (raw in listOf("BEGIN:VCARD\nFN:Sam Example\nEND:VCARD", "MECARD:N:Example,Sam;;")) {
            assertEquals(Kind.CONTACT, Payload.inspect(raw).kind)
            assertNull(Payload.inspect(raw).action)
        }
    }

    @Test fun preservesSmsNumberAndDecodedBodyAndBlocksAmbiguousDrafts() {
        val report = Payload.inspect("sms:+15550123456?body=%20Hi%2Bthere+friend%0AAgain%20")
        assertEquals(Handoff.Sms("+15550123456", " Hi+there+friend\nAgain "), report.action)
        assertEquals(listOf(Fact("To", "+15550123456"), Fact("Message", " Hi+there+friend\nAgain ")), report.facts)
        assertEquals(Handoff.Sms("+15550123456", "Bring: radio"), Payload.inspect("SMSTO:+15550123456:Bring: radio").action)
        assertNull(Payload.inspect("sms:123?body=one&body=two").action)
        assertNull(Payload.inspect("sms:123?body=%FF").action)
        assertNull(Payload.inspect("sms:123,456?body=Hi").action)
        assertNull(Payload.inspect("sms:123?body=Hi&subject=Hidden").action)
    }

    @Test fun dialAndEmailUseVisibleDraftsOnly() {
        assertEquals(Handoff.Dial("+15550123456"), Payload.inspect("tel:+15550123456").action)
        assertNull(Payload.inspect("tel:*123%23").action)
        val mail = Payload.inspect("mailto:hello@example.org?subject=Field%20day&body=Meet%20at%20noon")
        assertEquals(Kind.EMAIL, mail.kind)
        assertTrue(mail.action is Handoff.Email)
        assertEquals("Field day", mail.facts.first { it.label == "Subject" }.value)
        assertNull(Payload.inspect("mailto:hello@example.org?bcc=hidden@example.org").action)
    }

    @Test fun wifiShowsEscapedFieldsAndUnsupportedSecurityStaysCopyOnly() {
        val report = Payload.inspect("WIFI:T:WPA;S:Club\\; guest;P:pass\\:word;H:true;;")
        assertEquals(Kind.WIFI, report.kind)
        assertEquals(Handoff.Wifi("Club; guest", WifiSecurity.WPA2, "pass:word", true), report.action)
        assertTrue(report.facts.contains(Fact("Network name (SSID)", "Club; guest")))
        assertTrue("wifi-password" in report.ids())
        assertNull(Payload.inspect("WIFI:S:Old;T:WEP;P:1234567890;;").action)
        assertNull(Payload.inspect("WIFI:S:One;S:Two;T:nopass;;").action)
        assertNull(Payload.inspect("WIFI:S:Club;T:nopass;P:secret;;").action)
    }

    private fun Report.ids() = findings.map { it.id }.toSet()
}
