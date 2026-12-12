package com.tartanleaf.qrcheck

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidBehaviorTest {
    @Test fun browserIntentUsesChooserAroundExactViewAddress() {
        val intent = Handoff.Web("https://example.org/?utm_source=demo#page").intent()!!
        assertEquals(Intent.ACTION_CHOOSER, intent.action)
        val view = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertTrue(view.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals("https://example.org/?utm_source=demo#page", view.dataString)
    }

    @Test fun phoneAndSmsIntentsPrefillWithoutCallingOrSending() {
        val number = "+15550123456"
        val dial = Handoff.Dial(number).intent()!!
        assertEquals(Intent.ACTION_DIAL, dial.action)
        assertEquals(number, dial.data?.schemeSpecificPart)
        val body = " Bring your radio+charger\nThanks "
        val sms = Handoff.Sms(number, body).intent()!!
        assertEquals(Intent.ACTION_SENDTO, sms.action)
        assertEquals("smsto", sms.data?.scheme)
        assertEquals(number, sms.data?.schemeSpecificPart)
        assertEquals(body, sms.getStringExtra("sms_body"))
    }

    @Test fun wifiUsesSystemApprovalWhereAvailable() {
        val intent = Handoff.Wifi("Field Day", WifiSecurity.WPA2, "practice123", true).intent()
        if (Build.VERSION.SDK_INT >= 30) {
            assertEquals(Settings.ACTION_WIFI_ADD_NETWORKS, intent?.action)
            assertTrue(intent?.hasExtra(Settings.EXTRA_WIFI_NETWORK_LIST) == true)
        } else {
            assertNull(intent)
        }
    }

    @Test fun recentScansRoundTripCapAndErase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "history-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val recent = RecentScans(prefs)
            val fixture = Payload.inspect("https://example.org/?utm_source=poster")
            assertFalse(recent.enabled)
            recent.record(fixture, 0L)
            assertTrue(recent.entries().isEmpty())
            assertTrue(prefs.all.isEmpty())

            recent.setEnabled(true)
            for (time in 1L..55L) recent.record(fixture, time)
            val reopened = RecentScans(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            assertTrue(reopened.enabled)
            val scans = reopened.entries()
            assertEquals(50, scans.size)
            assertEquals(RecentScan(55L, fixture.raw, fixture.kind.label, fixture.summary), scans.first())
            assertEquals(6L, scans.last().time)

            reopened.clear()
            assertTrue(reopened.enabled)
            assertTrue(reopened.entries().isEmpty())
            reopened.record(fixture)
            reopened.setEnabled(false)
            reopened.setEnabled(true)
            assertTrue(reopened.entries().isEmpty())
        } finally {
            prefs.edit().clear().commit()
            context.deleteSharedPreferences(name)
        }
    }
}
