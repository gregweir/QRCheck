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
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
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
import com.google.android.material.textview.MaterialTextView

class ScanState : ViewModel() {
    var report: Report? = null
    val expanded = mutableSetOf<String>()
}

@Suppress("SetTextI18n")
class MainActivity : AppCompatActivity() {
    private lateinit var state: ScanState
    private lateinit var root: LinearLayout
    private lateinit var camera: CameraScan
    private val preferences by lazy { getSharedPreferences("qrcheck", MODE_PRIVATE) }
    private val hasCameraPermission get() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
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
                if (state.report != null) done() else finish()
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
        val report = state.report
        when {
            report != null -> verdict(report)
            !preferences.getBoolean("intro_seen", false) -> welcome()
            else -> scan()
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
        content.addView(text("QRCheck", 34, bold = true, heading = true), space(8))
        content.addView(text("Scan a QR code", 21, bold = true, heading = true), space(5))
        content.addView(text("Point the camera at the code. You’ll see what it contains before you choose what to do.", 16, R.color.subtle), space(16))
        if (!hasCameraPermission) {
            content.addView(text(getString(R.string.camera_rationale), 16), space(12))
            content.addView(button("Allow camera") { allowCamera() })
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
        content.addView(cameraBox, LinearLayout.LayoutParams(-1, dp(280), 1f))
        val status = text("Starting camera…", 14, R.color.subtle).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(status, space(12))
        val retry = button("Try camera again", outlined = true) { render() }.apply { visibility = View.GONE }
        content.addView(retry)
        camera.start(surface, { status.text = "Reading on this device" }, {
            status.text = "The camera couldn’t start. Close other apps using it and try again."
            retry.visibility = View.VISIBLE
        }, ::decoded)
    }

    private fun allowCamera() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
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
        if (state.report != null) return
        state.expanded.clear()
        state.report = Payload.inspect(raw)
        render()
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

    private fun open(action: Handoff) {
        try {
            action.intent()?.let(::startActivity)
        } catch (_: ActivityNotFoundException) {
            showHandoffError()
        } catch (_: SecurityException) {
            showHandoffError()
        } catch (_: IllegalArgumentException) {
            showHandoffError()
        }
    }

    private fun showHandoffError() {
        Toast.makeText(this, "This device couldn’t open that action. You can still copy the text.",
            Toast.LENGTH_LONG).show()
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
        state.report = null
        state.expanded.clear()
        render()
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
