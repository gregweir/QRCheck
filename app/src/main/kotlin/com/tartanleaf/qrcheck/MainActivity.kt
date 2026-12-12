package com.tartanleaf.qrcheck

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.Intent
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textview.MaterialTextView

enum class Screen { SCAN, RECENT, SETTINGS, VERDICT }

class ScanState : ViewModel() {
    var screen = Screen.SCAN
    var verdictBack = Screen.SCAN
    var report: Report? = null
    var dismissed: String? = null
    val expanded = mutableSetOf<String>()
}

@Suppress("SetTextI18n")
class MainActivity : AppCompatActivity() {
    private lateinit var state: ScanState
    private lateinit var root: LinearLayout
    private lateinit var camera: CameraScan
    private val preferences by lazy { getSharedPreferences("qrcheck", MODE_PRIVATE) }
    private val recent by lazy { RecentScans(preferences) }
    private val hasCameraPermission get() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        preferences.edit().putBoolean("camera_requested", true).apply()
        render()
    }
    private val cameraSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        state = ViewModelProvider(this)[ScanState::class.java]
        camera = CameraScan(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (state.screen) {
                    Screen.VERDICT -> done()
                    Screen.RECENT, Screen.SETTINGS -> navigate(Screen.SCAN)
                    Screen.SCAN -> finish()
                }
            }
        })
        render()
    }

    override fun onDestroy() {
        camera.close()
        super.onDestroy()
    }

    private fun render() {
        camera.stop()
        root = column().apply {
            isSaveFromParentEnabled = false
            setBackgroundColor(color(R.color.page))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        when (state.screen) {
            Screen.VERDICT -> verdict(requireNotNull(state.report))
            Screen.SETTINGS -> settings()
            Screen.RECENT -> recentScans()
            Screen.SCAN -> if (preferences.getBoolean("intro_seen", false)) scan() else welcome()
        }
    }

    private fun welcome() {
        val content = page()
        content.addView(text("QRCheck", 36, bold = true, heading = true), space(12))
        content.addView(text("This app shows you what a QR code does before anything happens. Nothing is uploaded, ever.", 20), space(22))
        content.addView(button("Start scanning") { finishIntro() }, space(8))
        content.addView(button("Skip", textOnly = true) { finishIntro() })
    }

    private fun finishIntro() {
        preferences.edit().putBoolean("intro_seen", true).apply()
        render()
    }

    private fun scan() {
        val content = page(fillViewport = true)
        content.addView(text("QRCheck", 34, bold = true, heading = true))
        val links = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, target) in listOf("Recent scans" to Screen.RECENT, "Settings" to Screen.SETTINGS)) {
            links.addView(button(label, textOnly = true) { navigate(target) }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.addView(links, space(4))
        content.addView(text("Scan a QR code", 21, bold = true, heading = true), space(5))
        content.addView(text("Point the camera at the code. You’ll see what it contains before you choose what to do.", 16, R.color.subtle), space(7))
        if (!hasCameraPermission) {
            content.addView(text(getString(R.string.camera_rationale), 16), space(12))
            val label = if (cameraNeedsSettings()) "Open camera settings" else "Allow camera"
            content.addView(button(label) { allowCamera() })
            content.addView(scanFooter(), space(8))
            return
        }
        val cameraBox = FrameLayout(this).apply {
            background = panel(dp(18), android.graphics.Color.BLACK)
            clipToOutline = true
        }
        val surface = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            contentDescription = "Live camera preview"
        }
        cameraBox.addView(surface, FrameLayout.LayoutParams(-1, -1))
        cameraBox.addView(ScanFrame(this), FrameLayout.LayoutParams(-1, -1))
        content.addView(cameraBox, LinearLayout.LayoutParams(-1, dp(280), 1f).apply { topMargin = dp(15) })
        val status = text("Starting camera…", 14, R.color.subtle).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(status, space(12))
        val retry = button("Try camera again", outlined = true) { render() }.apply { visibility = View.GONE }
        content.addView(retry)
        content.addView(scanFooter(), space(2))
        val dismissed = state.dismissed
        state.dismissed = null
        camera.start(surface, dismissed, { status.text = "Reading on this device" }, {
            status.text = "The camera couldn’t start. Close other apps using it and try again."
            retry.visibility = View.VISIBLE
        }, ::decoded)
    }

    private fun scanFooter() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL

        val publisher = button(getString(R.string.publisher_credit), textOnly = true) {
            open(Handoff.Web("https://www.tartanleaf.com/"), R.string.publisher_link_unavailable)
        }.apply {
            contentDescription = getString(R.string.publisher_link_description)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minimumWidth = 0
            setPadding(dp(8), paddingTop, dp(4), paddingBottom)
            setIconResource(R.drawable.tartanleaf_mark)
            iconTint = null
            iconSize = dp(20)
            iconPadding = dp(7)
            iconGravity = MaterialButton.ICON_GRAVITY_START
        }
        addView(publisher, LinearLayout.LayoutParams(0, -2, 3f))
        addView(privacyButton().apply {
            minimumWidth = 0
            setPadding(dp(4), paddingTop, dp(8), paddingBottom)
        }, LinearLayout.LayoutParams(0, -2, 2f))
    }

    private fun privacyButton() = button("Privacy policy", textOnly = true) {
        MaterialAlertDialogBuilder(this)
            .setTitle("QRCheck privacy policy")
            .setMessage(R.string.privacy_policy)
            .setPositiveButton("Done", null)
            .show()
    }

    private fun cameraNeedsSettings() = preferences.getBoolean("camera_requested", false) &&
        !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)

    private fun allowCamera() {
        if (cameraNeedsSettings()) {
            cameraSettings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)))
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Camera access")
                .setMessage(R.string.camera_rationale)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Allow camera") { _, _ -> requestCamera.launch(Manifest.permission.CAMERA) }
                .show()
        } else {
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    internal fun decoded(raw: String) {
        if (state.screen != Screen.SCAN) return
        val report = Payload.inspect(raw)
        recent.record(report)
        showVerdict(report, Screen.SCAN)
    }

    private fun showVerdict(report: Report, back: Screen) {
        state.expanded.clear()
        state.report = report
        state.verdictBack = back
        navigate(Screen.VERDICT)
    }

    private fun verdict(report: Report) {
        val content = page()
        content.addView(text("Review this QR code", 30, bold = true, heading = true), space(6))
        content.addView(text(report.kind.label, 16, R.color.forest, bold = true), space(18))

        content.addView(text("Decoded text", 19, bold = true, heading = true), space(8))
        content.addView(payloadBox(report.raw))
        for ((label, value) in report.facts) {
            content.addView(text(label, 14, R.color.subtle, bold = true), space(10))
            content.addView(text(value, 16).apply { textDirection = View.TEXT_DIRECTION_LTR })
        }

        content.addView(text("What to check", 19, bold = true, heading = true), space(20))
        report.findings.forEach { content.addView(finding(it), space(8)) }

        content.addView(text("Your options", 19, bold = true, heading = true), space(20))
        val action = report.action
        if (action != null && (action !is Handoff.Wifi || Build.VERSION.SDK_INT >= 30)) {
            content.addView(button(action.label()) { open(action) }, space(8))
        } else if (action is Handoff.Wifi) {
            content.addView(text("You can enter these details in your Wi-Fi settings.", 14, R.color.subtle), space(8))
        }
        content.addView(button("Copy text", outlined = true) { copy(report.raw) }, space(8))
        content.addView(button("Nothing — done", textOnly = true) { done() }, space(4))
    }

    private fun payloadBox(raw: String): View {
        val text = text(raw, 14).apply {
            typeface = Typeface.MONOSPACE
            textDirection = View.TEXT_DIRECTION_LTR
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        return object : NestedScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(170), MeasureSpec.AT_MOST))
            }
        }.apply {
            background = panel(dp(12), color(R.color.panel))
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
            addView(text, FrameLayout.LayoutParams(-1, -2))
        }
    }

    private fun finding(finding: Finding): View {
        val accent = color(when (finding.severity) {
            Severity.INFO -> R.color.info_accent
            Severity.CAUTION -> R.color.caution_accent
            Severity.WARNING -> R.color.warning_accent
        })
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = panel(dp(12), color(R.color.panel))
        }
        box.addView(View(this).apply { setBackgroundColor(accent) }, LinearLayout.LayoutParams(dp(3), -1))
        val content = column().apply { setPadding(dp(12), dp(10), dp(12), dp(4)) }
        box.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(text(finding.severity.label, 13, bold = true).apply { setTextColor(accent) })
        content.addView(text(finding.explanation, 15, bold = true), space(3))
        finding.detail?.let { content.addView(text(it, 14, R.color.subtle), space(4)) }
        val reason = text(finding.why, 15, R.color.subtle)
        lateinit var toggle: MaterialButton
        fun update() {
            val expanded = finding.id in state.expanded
            reason.visibility = if (expanded) View.VISIBLE else View.GONE
            toggle.text = if (expanded) "Hide why this matters" else "Why this matters"
            toggle.contentDescription = "${toggle.text}. ${finding.explanation}"
            ViewCompat.setStateDescription(toggle, if (expanded) "Expanded" else "Collapsed")
        }
        toggle = button("Why this matters", textOnly = true) {
            if (!state.expanded.add(finding.id)) state.expanded.remove(finding.id)
            update()
        }.apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(0, paddingTop, paddingRight, paddingBottom)
        }
        content.addView(reason, space(6))
        content.addView(toggle)
        update()
        return box
    }

    private fun open(action: Handoff, @StringRes unavailable: Int = R.string.handoff_unavailable) {
        try {
            action.intent()?.let(::startActivity)
        } catch (_: ActivityNotFoundException) {
            showHandoffError(unavailable)
        } catch (_: SecurityException) {
            showHandoffError(unavailable)
        } catch (_: IllegalArgumentException) {
            showHandoffError(unavailable)
        }
    }

    private fun showHandoffError(@StringRes message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun copy(raw: String) {
        val clip = ClipData.newPlainText("QR code", raw)
        clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun done() {
        if (state.verdictBack == Screen.SCAN) state.dismissed = state.report?.raw
        state.report = null
        state.expanded.clear()
        navigate(state.verdictBack)
    }

    private fun navigate(screen: Screen) {
        state.screen = screen
        render()
    }

    private fun secondaryPage(title: String): LinearLayout = page().apply {
        addView(button("Back to scan", textOnly = true) { navigate(Screen.SCAN) }.apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(0, paddingTop, paddingRight, paddingBottom)
        })
        addView(text(title, 30, bold = true, heading = true), space(6))
    }

    private fun settings() {
        val content = secondaryPage("Settings")
        val historyPanel = column().apply {
            background = panel(dp(14), color(R.color.panel))
            setPadding(dp(14), dp(6), dp(14), dp(14))
        }
        val clear = button("Clear history", outlined = true) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Clear recent scans?")
                .setMessage("This removes all the scans saved in QRCheck.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear history") { dialog, _ ->
                    recent.clear()
                    dialog.dismiss()
                    render()
                }
                .show()
        }.apply { isEnabled = recent.entries().isNotEmpty() }
        val toggle = MaterialSwitch(this).apply {
            text = "Save recent scans"
            setTextColor(color(R.color.ink))
            minHeight = dp(52)
            isChecked = recent.enabled
            setOnCheckedChangeListener { _, enabled ->
                recent.setEnabled(enabled)
                clear.isEnabled = recent.entries().isNotEmpty()
            }
        }
        historyPanel.addView(toggle)
        historyPanel.addView(text("Keeps up to 50 scans on this device. Turning this off clears the list.", 15, R.color.subtle))
        content.addView(historyPanel, space(20))
        content.addView(clear, space(12))
    }

    private fun recentScans() {
        val content = secondaryPage("Recent scans")
        val scans = recent.entries()
        if (scans.isEmpty()) {
            val message = if (recent.enabled) "No scans saved yet."
                else "History is off. You can turn it on in Settings."
            content.addView(text(message, 16, R.color.subtle), space(16))
        }
        for (scan in scans) {
            val card = column().apply {
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(color(R.color.outline)),
                    panel(dp(12), color(R.color.panel)), null)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isFocusable = true
                setOnClickListener { showVerdict(Payload.inspect(scan.payload), Screen.RECENT) }
            }
            val time = DateUtils.formatDateTime(this, scan.time, DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR)
            card.addView(text(time, 13, R.color.subtle))
            card.addView(text(scan.payload, 15).apply {
                typeface = Typeface.MONOSPACE
                textDirection = View.TEXT_DIRECTION_LTR
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, space(5))
            card.addView(text("${scan.kind} • ${scan.verdict}", 14, R.color.forest, bold = true), space(7))
            content.addView(card, space(10))
        }
    }

    private fun page(fillViewport: Boolean = false): LinearLayout {
        val scroll = NestedScrollView(this).apply {
            isFillViewport = fillViewport
            clipToPadding = false
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return column().apply {
            setPadding(dp(20), dp(18), dp(20), dp(16))
            scroll.addView(this, FrameLayout.LayoutParams(-1, -2))
        }
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun space(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun text(value: String, size: Int, tint: Int = R.color.ink, bold: Boolean = false, heading: Boolean = false) =
        MaterialTextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color(tint))
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            if (heading) ViewCompat.setAccessibilityHeading(this, true)
        }

    private fun button(label: String, outlined: Boolean = false, textOnly: Boolean = false, action: () -> Unit) =
        MaterialButton(
            if (textOnly) ContextThemeWrapper(this, R.style.ThemeOverlay_QRCheck_TextButton) else this,
            null,
            if (outlined) com.google.android.material.R.attr.materialButtonOutlinedStyle
            else com.google.android.material.R.attr.materialButtonStyle
        ).apply {
            text = label
            isAllCaps = false
            minHeight = dp(48)
            setOnClickListener { action() }
        }

    private fun panel(radius: Int, tint: Int) = GradientDrawable().apply {
        setColor(tint)
        cornerRadius = radius.toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun color(id: Int) = ContextCompat.getColor(this, id)
}
