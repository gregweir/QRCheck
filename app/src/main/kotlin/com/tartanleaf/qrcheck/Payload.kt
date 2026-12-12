package com.tartanleaf.qrcheck

import java.io.ByteArrayOutputStream
import java.net.IDN
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Locale

enum class Kind(val label: String) {
    WEB("Web link"), TEXT("Plain text"), WIFI("Wi-Fi network"), CONTACT("Contact card"),
    PHONE("Phone number"), SMS("Text message"), EMAIL("Email"), OTHER("Other QR action")
}

enum class Severity(val label: String) {
    INFO("Information"), CAUTION("Caution"), WARNING("Warning")
}

data class Fact(val label: String, val value: String)

data class Finding(
    val id: String,
    val severity: Severity,
    val explanation: String,
    val why: String,
    val detail: String? = null
)

enum class WifiSecurity { OPEN, WPA2, WPA3 }

sealed interface Handoff {
    data class Web(val uri: String) : Handoff
    data class Dial(val number: String) : Handoff
    data class Sms(val number: String, val body: String?) : Handoff
    data class Email(val address: String, val subject: String?, val body: String?) : Handoff
    data class Wifi(val ssid: String, val security: WifiSecurity, val password: String, val hidden: Boolean) : Handoff
}

data class Report(
    val raw: String,
    val kind: Kind,
    val facts: List<Fact>,
    val findings: List<Finding>,
    val action: Handoff?
) {
    val summary: String
        get() = findings.maxOf { it.severity }.takeIf { it != Severity.INFO }?.label
            ?: if (findings.any { it.id == "clean" }) "No common risk patterns found" else "Information"
}

object Payload {
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val phone = Regex("[+]?[0-9][0-9(). -]{0,39}")
    private val mailbox = Regex("[A-Za-z0-9._+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,63}")
    private val numericHostEnd = Regex("(?:[0-9]+|0x[0-9a-f]*)")
    private val decimalOctet = Regex("0|[1-9][0-9]{0,2}")
    private val shorteners = setOf(
        "bit.ly", "t.co", "tinyurl.com", "tiny.cc", "goo.gl", "ow.ly", "buff.ly", "is.gd",
        "cutt.ly", "rebrand.ly", "rb.gy", "shorturl.at", "lnkd.in", "amzn.to", "youtu.be",
        "s.id", "t.ly", "dub.sh", "adf.ly", "bitly.com", "trib.al", "surl.li", "linktr.ee"
    )
    private val cautionTlds = setOf("zip", "mov", "top", "tk", "ml", "ga", "cf", "gq", "rest", "click")
    private val trackingKeys = setOf(
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "ttclid", "twclid",
        "igshid", "igsh", "mc_cid", "mc_eid", "_ga", "_gl", "yclid", "li_fat_id"
    )
    private val lookalikeTlds = setOf("corn", "c0m", "coｍ", "nеt", "оrg")

    fun inspect(raw: String): Report {
        val prefix = scheme.find(raw)?.value?.lowercase(Locale.ROOT)
        return when {
            raw.startsWith("BEGIN:VCARD", ignoreCase = true) || prefix == "mecard:" ->
                other(raw, Kind.CONTACT, "This code contains a contact card.",
                    "A contact card can hold a name, phone numbers and other personal details. Review the text before copying it.")
            prefix == "http:" || prefix == "https:" -> web(raw, prefix.dropLast(1))
            prefix == "wifi:" -> wifi(raw)
            prefix == "tel:" -> dial(raw)
            prefix == "sms:" || prefix == "smsto:" -> sms(raw, prefix)
            prefix == "mailto:" -> email(raw)
            prefix != null -> other(raw, Kind.OTHER, "This code asks an app to handle a special address.",
                "Special addresses can tell another app to do something. QRCheck leaves this one as text.", Severity.CAUTION)
            else -> other(raw, Kind.TEXT, "This code contains plain text.",
                "Read it like a note. It may still ask you to do something.")
        }
    }

    private fun web(raw: String, protocol: String): Report {
        val uri = runCatching { URI(raw) }.getOrNull()
        val parts = uri?.let(::webAuthority)
        val findings = mutableListOf<Finding>()
        if (parts == null) {
            findings += Finding("web-format", Severity.WARNING, "This web address is hard to read safely.",
                "The address uses a format that can hide or change the destination. QRCheck offers this one as text.")
        } else {
            val (host, _, original) = parts
            val key = host.removeSuffix(".")
            val ending = key.substringAfterLast('.')
            if (shorteners.any { key == it || key.endsWith(".$it") }) {
                findings += Finding("shortener", Severity.CAUTION,
                    "This link is shortened. You can't see where it really goes unless you check it.",
                    "Short links hide the next address. If you expected a specific website, ask for its full address.")
            }
            val originalEnding = original.trimEnd('.', '。', '．', '｡')
                .split('.', '。', '．', '｡').last().lowercase(Locale.ROOT)
            if (host.split('.').any { it.startsWith("xn--") } || original.any { it.code > 127 } ||
                ending in lookalikeTlds || originalEnding in lookalikeTlds) {
                findings += Finding("idn", Severity.CAUTION,
                    "This web address may be pretending to be a site you know.",
                    "Some letters look alike across languages. Names starting with xn-- are written in a form browsers may display with those letters. Check the whole address. Many genuine sites use these names.")
            }
            if (host.startsWith('[') || numericHostEnd.matches(ending)) {
                findings += Finding("ip", Severity.WARNING, "This link uses a number as its web address.",
                    "A numbered address (an IP address) gives you no site name to check. Some home networks and work tools use them.")
            }
            if (ending in cautionTlds) {
                findings += Finding("tld", Severity.CAUTION, "The web address ends in .$ending.",
                    "This ending can be used by genuine sites. It can also make a link look familiar or like a file name. Check who gave you the code.")
            }
        }
        if (parts != null && !parts.canOpen) {
            findings += Finding("web-copy-only", Severity.CAUTION, "You can copy this address as text.",
                "Some browsers may read this address differently. Check the full text and where the code came from.")
        }
        val tracking = uri?.rawQuery.orEmpty().split('&', ';').mapNotNull { field ->
            percentDecode(field.substringBefore('='))
        }.distinctBy { it.lowercase(Locale.ROOT) }.filter {
            val name = it.lowercase(Locale.ROOT)
            name.startsWith("utm_") || name in trackingKeys
        }
        if (tracking.isNotEmpty()) {
            findings += Finding("tracking", Severity.INFO, "This link has tracking tags.",
                "Tracking tags can tell a site which poster, ad or message brought you there.", tracking.joinToString(", "))
        }
        if (protocol == "https") {
            findings += Finding("https", Severity.INFO, "This address uses HTTPS.",
                "Encryption means the connection is private — it does not mean the website is trustworthy.")
        } else {
            findings += Finding("http", Severity.CAUTION, "This address starts with HTTP.",
                "An HTTP connection may have no encryption. Keep passwords and payment details out of it.")
        }
        findings += Finding("redirects", Severity.INFO,
            "The app can't see where this address goes after redirects — it doesn't open the link.",
            "A site can send your browser to another address. Check the address again before entering personal details.")
        if (findings.all { it.id == "https" || it.id == "redirects" }) {
            findings.add(0, Finding("clean", Severity.INFO,
                "No common risk patterns found. Still check the address yourself before opening it.",
                "QRCheck checks patterns in the text. Anyone can make a QR code, so check where it came from."))
        }
        val action = parts?.takeIf { it.canOpen }?.let {
            val tail = uri.rawPath.orEmpty() + uri.rawQuery?.let { q -> "?$q" }.orEmpty() +
                uri.rawFragment?.let { f -> "#$f" }.orEmpty()
            Handoff.Web("$protocol://${it.host}${it.port}$tail")
        }
        return Report(raw, Kind.WEB, parts?.let { listOf(Fact("Website address", it.host + it.port)) }.orEmpty(),
            findings, action)
    }

    private data class Authority(val host: String, val port: String, val original: String, val canOpen: Boolean)

    private fun webAuthority(uri: URI): Authority? {
        val authority = uri.rawAuthority ?: return null
        if (authority.any { it == '@' || it == '%' || it.isISOControl() }) return null
        val original: String
        val host: String
        val port: String
        if (authority.startsWith('[')) {
            host = uri.host?.lowercase(Locale.ROOT) ?: return null
            original = host
            port = authority.substring(host.length)
        } else {
            original = authority.substringBefore(':')
            port = authority.substring(original.length)
            host = runCatching { IDN.toASCII(original, IDN.USE_STD3_ASCII_RULES) }
                .getOrNull()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it.length <= 254 } ?: return null
        }
        if (port.isNotEmpty() && (port.drop(1).any { it !in '0'..'9' } ||
                port.drop(1).toIntOrNull() !in 1..65535)) return null

        // Browsers accept several unusual spellings of IPv4. Only open canonical dotted decimal.
        val labels = host.removeSuffix(".").split('.')
        val numeric = numericHostEnd.matches(labels.last())
        val canonicalIp = labels.size == 4 && labels.all { decimalOctet.matches(it) && it.toInt() <= 255 }
        val canOpen = (!numeric || canonicalIp) && !host.endsWith('.') &&
            (host.startsWith('[') || labels.size >= 2) && original.all { it.code < 128 }
        return Authority(host, port, original, canOpen)
    }

    private fun dial(raw: String): Report {
        val number = percentDecode(raw.substringAfter(':'))
        val action = number?.takeIf(phone::matches)?.let(Handoff::Dial)
        return handoff(raw, Kind.PHONE, number?.let { listOf(Fact("Number", it)) }.orEmpty(), action,
            "This code fills in a number in your phone app.",
            "Check the number first. You choose whether to place the call.")
    }

    private fun sms(raw: String, prefix: String): Report {
        val rest = raw.substring(prefix.length)
        val number: String?
        val body: String?
        val supported: Boolean
        if (prefix == "smsto:") {
            number = percentDecode(rest.substringBefore(':'))
            body = if (':' in rest) percentDecode(rest.substringAfter(':')) else null
            supported = ':' !in rest || body != null
        } else {
            number = percentDecode(rest.substringBefore('?'))
            val query = headers(rest.substringAfter('?', ""), setOf("body"))
            body = query?.get("body")
            supported = query != null
        }
        val action = if (supported && number != null && phone.matches(number) && safeBody(body)) {
            Handoff.Sms(number, body)
        } else null
        val facts = listOfNotNull(number?.let { Fact("To", it) }, body?.let { Fact("Message", it) })
        return handoff(raw, Kind.SMS, facts, action, "This code fills in a text message.",
            "Read the number and message first. You choose whether to send it in your messaging app.")
    }

    private fun email(raw: String): Report {
        val rest = raw.substringAfter(':')
        val address = percentDecode(rest.substringBefore('?'))
        val fields = headers(rest.substringAfter('?', ""), setOf("subject", "body"))
        val subject = fields?.get("subject")
        val body = fields?.get("body")
        val action = if (address != null && mailbox.matches(address) && fields != null &&
            subject.orEmpty().none { it.isISOControl() } && safeBody(body)) {
            Handoff.Email(address, subject, body)
        } else null
        val facts = listOfNotNull(address?.let { Fact("To", it) }, subject?.let { Fact("Subject", it) },
            body?.let { Fact("Message", it) })
        return handoff(raw, Kind.EMAIL, facts, action, "This code fills in an email.",
            "Read the address and any message first. You choose whether to send it in your mail app.")
    }

    private fun wifi(raw: String): Report {
        val fields = wifiFields(raw.substringAfter(':'))
        val ssid = fields?.get("S")
        val type = fields?.get("T").orEmpty()
        val password = fields?.get("P").orEmpty()
        val hidden = fields?.get("H").orEmpty()
        val security = when (type.uppercase(Locale.ROOT)) {
            "", "NOPASS" -> WifiSecurity.OPEN
            "WPA", "WPA2" -> WifiSecurity.WPA2
            "SAE", "WPA3" -> WifiSecurity.WPA3
            else -> null
        }
        val passwordSupported = when (security) {
            WifiSecurity.OPEN -> password.isEmpty()
            WifiSecurity.WPA2 -> password.length in 8..63 && password.all { it in ' '..'~' }
            WifiSecurity.WPA3 -> password.length in 1..63 && password.all { it in ' '..'~' }
            null -> false
        }
        val action = if (ssid != null && ssid.toByteArray(Charsets.UTF_8).size in 1..32 &&
            ssid.none { it.isISOControl() } && security != null && passwordSupported &&
            hidden.lowercase(Locale.ROOT) in setOf("", "true", "false") &&
            fields.keys.all { it in setOf("S", "T", "P", "H") }) {
            Handoff.Wifi(ssid, security, password, hidden.equals("true", ignoreCase = true))
        } else null
        val facts = listOfNotNull(ssid?.let { Fact("Network name (SSID)", it) },
            fields?.let { Fact("Password type", if (type.isEmpty() || type.equals("nopass", true)) "Open (no password)" else type) })
        val findings = mutableListOf(Finding("wifi", Severity.CAUTION, "This code contains Wi-Fi settings.",
            "Check the network name with the person who gave you the code before joining."))
        if (password.isNotEmpty() || (fields == null && "P:" in raw)) {
            findings += Finding("wifi-password", Severity.CAUTION, "The Wi-Fi password is visible in the decoded text.",
                "People who can see your screen can read the password. Think before copying or saving it.")
        }
        return Report(raw, Kind.WIFI, facts, findings, action)
    }

    private fun handoff(raw: String, kind: Kind, facts: List<Fact>, action: Handoff?, text: String, why: String): Report =
        if (action != null) Report(raw, kind, facts, listOf(Finding("handoff", Severity.INFO, text, why)), action)
        else Report(raw, kind, facts, listOf(Finding("handoff-format", Severity.CAUTION,
            "This code has details QRCheck can't pass to another app.",
            "Read the decoded text to see everything the code contains. You can copy it if you choose.")), null)

    private fun other(raw: String, kind: Kind, text: String, why: String, severity: Severity = Severity.INFO) =
        Report(raw, kind, emptyList(), listOf(Finding("type", severity, text, why)), null)

    private fun headers(query: String, allowed: Set<String>): Map<String, String>? {
        if (query.isEmpty()) return emptyMap()
        val fields = mutableMapOf<String, String>()
        for (field in query.split('&')) {
            if ('=' !in field) return null
            val name = percentDecode(field.substringBefore('='))?.lowercase(Locale.ROOT) ?: return null
            val value = percentDecode(field.substringAfter('=')) ?: return null
            if (name !in allowed || fields.put(name, value) != null) return null
        }
        return fields
    }

    private fun wifiFields(raw: String): Map<String, String>? {
        val fields = mutableMapOf<String, String>()
        val field = StringBuilder()
        var escaped = false
        for (char in raw) {
            when {
                escaped -> { field.append(char); escaped = false }
                char == '\\' -> escaped = true
                char == ';' -> {
                    if (field.isNotEmpty()) {
                        val text = field.toString()
                        if (':' !in text || fields.put(text.substringBefore(':'), text.substringAfter(':')) != null) return null
                        field.clear()
                    }
                }
                else -> field.append(char)
            }
        }
        return fields.takeIf { !escaped && field.isEmpty() }
    }

    private fun safeBody(value: String?) = value.orEmpty().none {
        it.isISOControl() && it != '\r' && it != '\n' && it != '\t'
    }

    // URI escapes represent UTF-8. A literal plus stays a plus, including in message bodies.
    private fun percentDecode(value: String): String? {
        if ('%' !in value) return value
        val result = StringBuilder()
        var index = 0
        while (index < value.length) {
            if (value[index] != '%') {
                result.append(value[index++])
                continue
            }
            val bytes = ByteArrayOutputStream()
            while (index < value.length && value[index] == '%') {
                if (index + 2 >= value.length) return null
                val hex = value.substring(index + 1, index + 3)
                if (hex.any { it !in "0123456789abcdefABCDEF" }) return null
                bytes.write(hex.toInt(16))
                index += 3
            }
            try {
                result.append(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())))
            } catch (_: CharacterCodingException) {
                return null
            }
        }
        return result.toString()
    }
}
