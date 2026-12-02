package org.infiniforge.fx.gles

import android.opengl.EGL14
import org.infiniforge.fx.api.*

sealed interface GlesStereoCapture {
    data class Pending(val reason: String) : GlesStereoCapture
    /** Eye textures are owned by the pairer and valid only until the next capture/reset/close. Render immediately. */
    data class Ready(val input: FxStereoInput.Separate, val firstFrameNumber: Long, val lastFrameNumber: Long) : GlesStereoCapture
    data class Failure(val code: String, val message: String) : GlesStereoCapture
}

/** Copies alternating-eye frames before a core can overwrite its reusable video texture. */
class GlesStereoFramePairer(renderTargetBudgetBytes: Long = 128L * 1024L * 1024L) : AutoCloseable {
    private val thread = Thread.currentThread()
    private val context = EGL14.eglGetCurrentContext()
    private val capabilities: GlesCapabilities
    private val pool: SurfacePool
    private val passes = GlesPassRenderer()
    private val pairer = FxStereoFramePairer<FxTexture>()
    private var left: FxSurface? = null
    private var right: FxSurface? = null
    private var lastFrame = -1L
    private var version = 0L
    private var closed = false
    private var lost = false

    init {
        require(context != EGL14.EGL_NO_CONTEXT)
        require(renderTargetBudgetBytes >= 4L * 1024L * 1024L)
        capabilities = GlesCapabilities.query()
        pool = SurfacePool(capabilities.maxTextureSize, renderTargetBudgetBytes)
    }
    fun capture(frameNumber: Long, eye: FxStereoEye?, texture: FxTexture, duplicate: Boolean = false): GlesStereoCapture {
        checkThread()
        require(frameNumber >= 0)
        if (closed || lost) return GlesStereoCapture.Failure("closed", "Stereo frame pairer is unavailable")
        if (duplicate || frameNumber <= lastFrame) return GlesStereoCapture.Pending("Duplicate/stale frame ignored")
        if (eye == null) {
            pairer.reset(); lastFrame = frameNumber
            return GlesStereoCapture.Pending("Waiting for an authoritative shutter-eye signal")
        }
        if (texture.target != FxTextureTarget.TEXTURE_2D)
            return GlesStereoCapture.Failure("unsupported-texture-target", "Capture requires GL_TEXTURE_2D")
        if (texture.width > capabilities.maxTextureSize || texture.height > capabilities.maxTextureSize)
            return GlesStereoCapture.Failure("texture-limit", "Capture exceeds GLES maximum texture size")
        val state = GlesStateSnapshot()
        try {
            val (w, h) = FxStereoInput.Separate(texture, texture).eyeSize()
            if (left?.width != w || left?.height != h) {
                resetFrames(); pool.trimFree()
                left = pool.acquire(w, h); right = pool.acquire(w, h)
            }
            val destination = if (eye == FxStereoEye.LEFT) left!! else right!!
            if (destination.texture == texture.name) return GlesStereoCapture.Failure("feedback-loop", "Cannot recapture the pairer's own eye texture")
            passes.draw(FxShaders.COPY, destination.target(), listOf(texture), mapOf("uInput" to 0))
            lastFrame = frameNumber
            val pair = pairer.accept(frameNumber, eye, destination.input())
                ?: return GlesStereoCapture.Pending("Waiting for the adjacent opposite-eye frame")
            version++
            return GlesStereoCapture.Ready(FxStereoInput.Separate(pair.left, pair.right, version), pair.firstFrameNumber, pair.lastFrameNumber)
        } catch (error: IllegalArgumentException) {
            resetFrames()
            return GlesStereoCapture.Failure("invalid-input", error.message ?: "Invalid frame")
        } catch (error: IllegalStateException) {
            resetFrames()
            return GlesStereoCapture.Failure("gles-error", error.message ?: "Stereo frame capture failed")
        } finally { state.restore() }
    }
    fun reset() { checkThread(); check(!closed && !lost); resetFrames() }
    fun abandonAfterContextLoss() {
        check(Thread.currentThread() === thread)
        lost = true; pairer.reset(); left = null; right = null; lastFrame = -1
        pool.abandonAfterContextLoss(); passes.abandonAfterContextLoss()
    }
    override fun close() {
        checkThread()
        if (closed) return
        if (!lost) {
            val state = GlesStateSnapshot()
            try { resetFrames(); pool.releaseAll(); passes.close() } finally { state.restore() }
        }
        closed = true
    }
    private fun resetFrames() {
        listOfNotNull(left, right).forEach(pool::release)
        left = null; right = null; lastFrame = -1; pairer.reset()
    }
    private fun checkThread() {
        check(Thread.currentThread() === thread) { "Capture must run on its creation thread" }
        check(lost || EGL14.eglGetCurrentContext() == context) { "Capture's EGL context is not current" }
    }
}
