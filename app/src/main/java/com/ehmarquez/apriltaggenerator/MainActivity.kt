package com.ehmarquez.apriltaggenerator

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import kotlin.math.abs

/**
 * Displays an AprilTag / ArUco marker at a selectable frame rate, with a
 * moving ball, binary frame counter and toggling corner square so a camera
 * watching the screen can detect a frozen feed.
 */
class MainActivity : Activity(), Choreographer.FrameCallback {

    private lateinit var markerView: MarkerView
    private lateinit var idInput: EditText
    private lateinit var idRangeLabel: TextView
    private lateinit var playPauseButton: Button
    private lateinit var controlsPanel: ScrollView

    private var family: TagFamily = TagFamilies.all[0]
    private var tagId: Int = 0
    private var targetFps: Int = 30
    private var running: Boolean = false
    private var alternateId: Boolean = false
    private var immersive: Boolean = false

    private var frame: Long = 0
    private var ballTimeSeconds: Float = 0f
    private var oledMode: Boolean = false
    private var pixelShift: Boolean = false
    private var tagBrightness: Float = 0.75f
    private var nextFrameTimeNanos: Long = 0
    private var lastAdvanceNanos: Long = 0
    private var measuredFps: Float = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        markerView = MarkerView(this)
        controlsPanel = ScrollView(this).apply {
            addView(buildControls())
            setBackgroundColor(0xFFF2F2F2.toInt())
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                markerView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
                ),
            )
            addView(
                controlsPanel,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        setContentView(root)

        // Tap the marker area to show/hide controls (handy in fullscreen).
        markerView.setOnClickListener {
            controlsPanel.visibility =
                if (controlsPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        syncMarkerView()
        setRunning(true)
    }

    override fun onPause() {
        super.onPause()
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onResume() {
        super.onResume()
        if (running) {
            nextFrameTimeNanos = 0
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    // ---- Frame pacing ----------------------------------------------------

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)

        val periodNanos = 1_000_000_000L / targetFps
        if (nextFrameTimeNanos == 0L) nextFrameTimeNanos = frameTimeNanos
        if (frameTimeNanos < nextFrameTimeNanos) return

        // Advance one frame; if we fell far behind (e.g. app was paused),
        // resync instead of bursting through catch-up frames.
        nextFrameTimeNanos += periodNanos
        if (nextFrameTimeNanos < frameTimeNanos - periodNanos) {
            nextFrameTimeNanos = frameTimeNanos + periodNanos
        }
        frame++

        if (lastAdvanceNanos != 0L) {
            val dt = (frameTimeNanos - lastAdvanceNanos) / 1e9f
            if (dt > 0f) {
                // Real elapsed time, so the ball keeps a fixed speed
                // regardless of the selected frame rate.
                ballTimeSeconds += dt
                val instant = 1f / dt
                measuredFps =
                    if (measuredFps == 0f) instant else measuredFps * 0.85f + instant * 0.15f
            }
        }
        lastAdvanceNanos = frameTimeNanos
        syncMarkerView()
    }

    private fun setRunning(value: Boolean) {
        running = value
        playPauseButton.text = if (running) "Pause" else "Play"
        if (running) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            nextFrameTimeNanos = 0
            lastAdvanceNanos = 0
            measuredFps = 0f
            Choreographer.getInstance().removeFrameCallback(this)
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            Choreographer.getInstance().removeFrameCallback(this)
        }
        syncMarkerView()
    }

    private fun syncMarkerView() {
        markerView.family = family
        markerView.tagId = displayedId()
        markerView.frame = frame
        markerView.ballTimeSeconds = ballTimeSeconds
        markerView.measuredFps = measuredFps
        markerView.targetFps = targetFps
        markerView.running = running
        markerView.oledMode = oledMode
        markerView.pixelShift = pixelShift
        markerView.tagBrightness = tagBrightness
        markerView.invalidate()
    }

    private fun displayedId(): Int =
        if (alternateId && frame % 2L == 1L) {
            (tagId + 1) % family.count
        } else {
            tagId
        }

    // ---- Display refresh-rate request -------------------------------------

    /**
     * Ask the display for the mode whose refresh rate is closest to the
     * selected frame rate, so e.g. 30 fps content is not paced against a
     * 120 Hz panel unnecessarily. Best-effort: the Choreographer pacing
     * above is what actually controls the update rate.
     */
    private fun requestDisplayRefreshRate() {
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return
        val modes = display.supportedModes ?: return
        val best = modes.minByOrNull { abs(it.refreshRate - targetFps) } ?: return
        val attrs = window.attributes
        if (attrs.preferredDisplayModeId != best.modeId) {
            attrs.preferredDisplayModeId = best.modeId
            window.attributes = attrs
        }
    }

    // ---- Controls ----------------------------------------------------------

    private fun buildControls(): View {
        val pad = (12 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        // Family selector
        column.addView(label("Tag family"))
        val familySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                TagFamilies.all.map { "${it.displayName}  (ids 0-${it.count - 1})" },
            )
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?, view: View?, position: Int, id: Long,
                ) {
                    family = TagFamilies.all[position]
                    setTagId(tagId) // clamps to the new family's range
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        column.addView(familySpinner)

        // Tag ID picker: prev / number input / next
        idRangeLabel = label("Tag ID")
        column.addView(idRangeLabel)
        val idRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val prevButton = Button(this).apply {
            text = "◀ Prev"
            setOnClickListener { setTagId(tagId - 1) }
        }
        idInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            gravity = Gravity.CENTER
            setText(tagId.toString())
            setOnEditorActionListener { _, _, _ ->
                setTagId(text.toString().toIntOrNull() ?: tagId)
                true
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) setTagId(text.toString().toIntOrNull() ?: tagId)
            }
        }
        val nextButton = Button(this).apply {
            text = "Next ▶"
            setOnClickListener { setTagId(tagId + 1) }
        }
        idRow.addView(prevButton)
        idRow.addView(
            idInput,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        idRow.addView(nextButton)
        column.addView(idRow)

        // Frame-rate selector
        column.addView(label("Frame rate (tag + animation updates)"))
        val fpsOptions = listOf(1, 2, 5, 10, 15, 24, 30, 60, 120, 144, 170, 185)
        val fpsSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                fpsOptions.map { "$it fps" },
            )
            setSelection(fpsOptions.indexOf(targetFps))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?, view: View?, position: Int, id: Long,
                ) {
                    targetFps = fpsOptions[position]
                    nextFrameTimeNanos = 0
                    measuredFps = 0f
                    requestDisplayRefreshRate()
                    syncMarkerView()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        column.addView(fpsSpinner)

        // Tag size slider
        column.addView(label("Tag size (% of screen width)"))
        val sizeSlider = SeekBar(this).apply {
            max = 80 // 20% .. 100%
            progress = 65 // 85%
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    markerView.tagWidthFraction = (20 + progress) / 100f
                    markerView.invalidate()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        column.addView(sizeSlider)

        // Toggles
        val alternateCheck = CheckBox(this).apply {
            text = "Alternate tag ID each frame (ID, ID+1, ID, ...)"
            setOnCheckedChangeListener { _, checked ->
                alternateId = checked
                syncMarkerView()
            }
        }
        column.addView(alternateCheck)

        val brightnessCheck = CheckBox(this).apply {
            text = "Maximum brightness"
            setOnCheckedChangeListener { _, checked ->
                val attrs = window.attributes
                attrs.screenBrightness = if (checked) 1f else -1f
                window.attributes = attrs
            }
        }
        column.addView(brightnessCheck)

        val oledCheck = CheckBox(this).apply {
            text = "OLED dark mode (black background, grey tag cells)"
            setOnCheckedChangeListener { _, checked ->
                oledMode = checked
                syncMarkerView()
            }
        }
        column.addView(oledCheck)

        val shiftCheck = CheckBox(this).apply {
            text = "Slow pixel shift (spread OLED burn-in; moves marker)"
            setOnCheckedChangeListener { _, checked ->
                pixelShift = checked
                syncMarkerView()
            }
        }
        column.addView(shiftCheck)

        // Tag brightness slider (OLED mode): 10% .. 100%
        column.addView(label("Tag brightness in OLED mode (%)"))
        val brightnessSlider = SeekBar(this).apply {
            max = 90 // 10% .. 100%
            progress = 65 // 75%
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    tagBrightness = (10 + progress) / 100f
                    syncMarkerView()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        column.addView(brightnessSlider)

        // Buttons
        val buttonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        playPauseButton = Button(this).apply {
            text = "Pause"
            setOnClickListener { setRunning(!running) }
        }
        val fullscreenButton = Button(this).apply {
            text = "Fullscreen"
            setOnClickListener { setImmersiveMode(!immersive) }
        }
        val resetButton = Button(this).apply {
            text = "Reset frame"
            setOnClickListener {
                frame = 0
                ballTimeSeconds = 0f
                syncMarkerView()
            }
        }
        buttonRow.addView(playPauseButton)
        buttonRow.addView(fullscreenButton)
        buttonRow.addView(resetButton)
        column.addView(buttonRow)

        column.addView(
            label("Tap the marker area to show/hide these controls."),
        )
        return column
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        setPadding(0, (8 * resources.displayMetrics.density).toInt(), 0, 0)
    }

    private fun setTagId(value: Int) {
        tagId = value.coerceIn(0, family.count - 1)
        if (::idInput.isInitialized) {
            val text = tagId.toString()
            if (idInput.text.toString() != text) idInput.setText(text)
        }
        if (::idRangeLabel.isInitialized) {
            idRangeLabel.text = "Tag ID (0-${family.count - 1})"
        }
        syncMarkerView()
    }

    private fun setImmersiveMode(value: Boolean) {
        immersive = value
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController ?: return
            if (value) {
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (value) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
        controlsPanel.visibility = if (value) View.GONE else View.VISIBLE
    }
}
