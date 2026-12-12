package com.tartanleaf.qrcheck

import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi

internal fun Handoff.label() = when (this) {
    is Handoff.Web -> "Open in browser"
    is Handoff.Dial -> "Open phone dialer"
    is Handoff.Sms -> "Compose text message"
    is Handoff.Email -> "Compose email"
    is Handoff.Wifi -> "Join this Wi-Fi network"
}

internal fun Handoff.intent(): Intent? = when (this) {
    is Handoff.Web -> {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
        Intent.createChooser(view, "Open in browser")
    }
    is Handoff.Dial -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
    is Handoff.Sms -> Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).apply {
        body?.let { putExtra("sms_body", it) }
    }
    is Handoff.Email -> {
        val query = listOfNotNull(subject?.let { "subject=${Uri.encode(it)}" },
            body?.let { "body=${Uri.encode(it)}" }).joinToString("&")
        val mailto = "mailto:" + Uri.encode(address, "@+") + if (query.isEmpty()) "" else "?$query"
        Intent(Intent.ACTION_SENDTO, Uri.parse(mailto))
    }
    is Handoff.Wifi -> if (Build.VERSION.SDK_INT >= 30) wifiIntent() else null
}

@RequiresApi(30)
private fun Handoff.Wifi.wifiIntent(): Intent {
    val network = WifiNetworkSuggestion.Builder().setSsid(ssid).setIsHiddenSsid(hidden).apply {
        when (security) {
            WifiSecurity.WPA2 -> setWpa2Passphrase(password)
            WifiSecurity.WPA3 -> setWpa3Passphrase(password)
            WifiSecurity.OPEN -> Unit
        }
    }.build()
    return Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
        .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network))
}
