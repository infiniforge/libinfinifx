package org.infiniforge.fx.sample

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.util.Log
import android.view.Surface
import android.widget.*
import org.infiniforge.fx.api.*
import org.infiniforge.fx.gles.*
import java.nio.ByteBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Standalone synthetic stereo fixtures; the library itself owns no Activity or sensor subscription. */
class StereoDemoActivity : Activity(), SensorEventListener {
    private lateinit var surface: GLSurfaceView
    private val renderer = StereoRenderer()
    private val tilt = FxStereoTiltController()
    private lateinit var sensors: SensorManager
    private var motionSensor: Sensor? = null
    private var resumed = false
    private var tiltEnabled = false
    private lateinit var position: SeekBar
    private lateinit var motion: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensors = getSystemService(SENSOR_SERVICE) as SensorManager
        motionSensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        surface = GLSurfaceView(this).apply { setEGLContextClientVersion(3); preserveEGLContextOnPause = false }
        surface.setRenderer(renderer)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val inputs = listOf("Separate eyes", "Parallel pair", "Cross-eye pair", "Anaglyph", "Warped Cardboard", "Shutter frames")
        val input = Spinner(this).apply { adapter = ArrayAdapter(this@StereoDemoActivity, android.R.layout.simple_spinner_dropdown_item, inputs) }
        input.onItemSelectedListener = selection { renderer.inputIndex = it }
        val modes = FxStereoMode.entries
        val output = Spinner(this).apply { adapter = ArrayAdapter(this@StereoDemoActivity, android.R.layout.simple_spinner_dropdown_item,
            listOf("Flat left", "Flat right", "Anaglyph", "Parallel", "Cross-eye", "Cardboard", "Tilt viewpoint")) }
        output.onItemSelectedListener = selection {
            renderer.mode = modes[it]; tiltEnabled = modes[it] == FxStereoMode.VIEWPOINT
            updateSensors()
        }
        motion = CheckBox(this).apply {
            text = "Use phone tilt"; isChecked = motionSensor != null; isEnabled = motionSensor != null
            setOnCheckedChangeListener { _, _ -> updateSensors() }
        }
        position = SeekBar(this).apply {
            max = 1000; progress = 500
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
                override fun onProgressChanged(bar: SeekBar?, value: Int, user: Boolean) {
                    if (user) { motion.isChecked = false; renderer.viewPosition = value / 1000f }
                }
            })
        }
        root.addView(input); root.addView(output)
        root.addView(TextView(this).apply { text = "Tilt viewpoint: tilt left/right or use the slider. Anaglyph input recovers grayscale eyes.\n" +
            if (motionSensor == null) "No motion sensor; use the slider." else "Motion sensor available." })
        root.addView(motion); root.addView(position)
        root.addView(Button(this).apply { text = "Recenter tilt"; setOnClickListener { tilt.recenter(); renderer.viewPosition = .5f; position.progress = 500 } })
        root.addView(surface, LinearLayout.LayoutParams(-1, 0, 1f)); setContentView(root)
    }
    private fun selection(block: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, at: Int, id: Long) = block(at)
    }
    private fun updateSensors() {
        sensors.unregisterListener(this)
        if (!::motion.isInitialized) return
        if (resumed && tiltEnabled && motion.isChecked) motionSensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }
    override fun onResume() { super.onResume(); resumed = true; tilt.reset(); surface.onResume(); updateSensors() }
    override fun onPause() { resumed = false; sensors.unregisterListener(this); surface.onPause(); super.onPause() }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onSensorChanged(event: SensorEvent) {
        val rotation = when (windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0
        }
        val value = tilt.updateAcceleration(event.values[0], event.values[1], event.values[2], event.timestamp, rotation)
        renderer.viewPosition = value; position.progress = (value * 1000).toInt()
    }

    private class StereoRenderer : GLSurfaceView.Renderer {
        @Volatile var inputIndex = 0
        @Volatile var mode = FxStereoMode.FLAT_LEFT
        @Volatile var viewPosition = .5f
        private lateinit var stereo: GlesStereoRenderer
        private lateinit var pairer: GlesStereoFramePairer
        private var inputs: List<FxStereoInput> = emptyList()
        private val lens = FxStereoLensProfile(FxStereoLens(.8f,.2f,.45f,.5f,.9f), FxStereoLens(.8f,.2f,.55f,.5f,.9f))
        private var width = 1; private var height = 1
        private var lastFailure: String? = null
        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            stereo = GlesStereoRenderer(); pairer = GlesStereoFramePairer()
            val left = fixture(false); val right = fixture(true)
            val separate = FxStereoInput.Separate(left, right)
            fun converted(mode: FxStereoMode): FxTexture {
                val packed = mode != FxStereoMode.ANAGLYPH
                val target = target(if (packed) 640 else 320, 180)
                val result = stereo.render(separate, target, FxStereoOptions(mode, lensProfile = lens))
                check(result is FxRenderResult.Success) { result.toString() }
                return FxTexture(target.attachedTextureName!!, target.width, target.height)
            }
            val parallel = converted(FxStereoMode.PARALLEL)
            val crossed = converted(FxStereoMode.CROSS_EYE)
            val anaglyph = converted(FxStereoMode.ANAGLYPH)
            val cardboard = converted(FxStereoMode.CARDBOARD)
            pairer.capture(0, FxStereoEye.LEFT, left)
            val shutter = pairer.capture(1, FxStereoEye.RIGHT, right) as GlesStereoCapture.Ready
            inputs = listOf(separate, FxStereoInput.SideBySide(parallel), FxStereoInput.SideBySide(crossed,FxStereoOrder.CROSS_EYE),
                FxStereoInput.Anaglyph(anaglyph), FxStereoInput.SideBySide(cardboard,lensProfile=lens), shutter.input)
            lastFailure = null
        }
        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { this.width = width.coerceAtLeast(1); this.height = height.coerceAtLeast(1) }
        override fun onDrawFrame(gl: GL10?) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glViewport(0,0,width,height)
            GLES30.glClearColor(.03f,.03f,.03f,1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (inputs.isEmpty()) return
            val result = stereo.render(inputs[inputIndex.coerceIn(inputs.indices)], FxRenderTarget(0,width,height),
                FxStereoOptions(mode,viewPosition=viewPosition,lensProfile=lens))
            if (result is FxRenderResult.Failure && result.message != lastFailure) {
                lastFailure = result.message; Log.e("InfiniFXStereo", "${result.code}: ${result.message}")
            }
        }
        private fun fixture(right: Boolean): FxTexture {
            val data = ByteBuffer.allocateDirect(320*180*4)
            val center = if (right) 152 else 168
            for (y in 0 until 180) for (x in 0 until 320) {
                val foreground = x in center-42..center+42 && y in 46..130
                val checker = ((x/12+y/12)%2)*35
                val rgb = if (foreground) intArrayOf(180+(x-center+42)*60/84,55+y/4,30)
                    else intArrayOf(28+checker,50+checker,90+checker)
                data.put(rgb[0].toByte());data.put(rgb[1].toByte());data.put(rgb[2].toByte());data.put(255.toByte())
            }
            data.position(0)
            val tex = target(320,180).attachedTextureName!!
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,tex)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D,0,0,0,320,180,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_BYTE,data)
            return FxTexture(tex,320,180)
        }
        private fun target(w: Int, h: Int): FxRenderTarget {
            val texture = IntArray(1); val framebuffer = IntArray(1)
            GLES30.glGenTextures(1,texture,0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,texture[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MIN_FILTER,GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MAG_FILTER,GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_WRAP_S,GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_WRAP_T,GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D,0,GLES30.GL_RGBA8,w,h,0,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_BYTE,null)
            GLES30.glGenFramebuffers(1,framebuffer,0);GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER,framebuffer[0])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER,GLES30.GL_COLOR_ATTACHMENT0,GLES30.GL_TEXTURE_2D,texture[0],0)
            check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)==GLES30.GL_FRAMEBUFFER_COMPLETE)
            return FxRenderTarget(framebuffer[0],w,h,texture[0])
        }
    }
}
