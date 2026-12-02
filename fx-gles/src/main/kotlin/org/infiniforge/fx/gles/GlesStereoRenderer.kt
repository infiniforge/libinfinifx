package org.infiniforge.fx.gles

import android.opengl.EGL14
import org.infiniforge.fx.api.*

/**
 * GLES3 stereo conversion and bounded intermediate-view synthesis. No codecs, files or sensors.
 * Construct/use/close on the owning GL thread with its context current. Inputs and outputs stay host-owned.
 */
class GlesStereoRenderer(renderTargetBudgetBytes: Long = 128L * 1024L * 1024L) : AutoCloseable {
    private val ownerThread = Thread.currentThread()
    private val context = EGL14.eglGetCurrentContext()
    val capabilities: GlesCapabilities
    private val pool: SurfacePool
    private val passes = GlesPassRenderer()
    private var preparedInput: FxStereoInput? = null
    private var left: FxSurface? = null
    private var right: FxSurface? = null
    private var depth: FxSurface? = null
    private var depthOptions: FxStereoDepthOptions? = null
    private var closed = false
    private var lost = false

    init {
        require(context != EGL14.EGL_NO_CONTEXT) { "Create GlesStereoRenderer with a current GLES3 context" }
        require(renderTargetBudgetBytes >= 4L * 1024L * 1024L)
        capabilities = GlesCapabilities.query()
        pool = SurfacePool(capabilities.maxTextureSize, renderTargetBudgetBytes)
    }

    fun render(input: FxStereoInput, target: FxRenderTarget, options: FxStereoOptions = FxStereoOptions()): FxRenderResult {
        checkThread()
        if (closed || lost) return FxRenderResult.Failure("closed", "Stereo renderer is closed or its context was lost")
        validate(input, target)?.let { return it }
        val state = GlesStateSnapshot()
        try {
            prepare(input)
            val l = left!!.input(); val r = right!!.input()
            val split = options.mode in setOf(FxStereoMode.PARALLEL, FxStereoMode.CROSS_EYE, FxStereoMode.CARDBOARD)
            val viewportWidth = target.width * (target.viewport.right - target.viewport.left)
            val viewportHeight = target.height * (target.viewport.top - target.viewport.bottom)
            val imageAspect = l.width.toFloat() / l.height
            val outputAspect = viewportWidth / viewportHeight / if (split) 2f else 1f
            val fit = if (imageAspect > outputAspect) floatArrayOf(1f, outputAspect / imageAspect)
                else floatArrayOf(imageAspect / outputAspect, 1f)
            val uniforms = mutableMapOf<String, Any>("uLeft" to 0, "uRight" to 1, "uFit" to fit)
            if (options.mode == FxStereoMode.VIEWPOINT) {
                // Endpoints need no correspondence, but bind a valid third texture in all cases.
                val useDepth = options.viewPosition > 0f && options.viewPosition < 1f
                val map = if (useDepth) prepareDepth(options.depth) else null
                uniforms += mapOf("uDepth" to 2, "uPosition" to options.viewPosition,
                    "uRangeUv" to (if (map == null) 0f else options.depth.searchRadiusPixels.toFloat() / map.width))
                passes.draw(StereoShaders.STEREO_VIEWPOINT, target, listOf(l, r, map?.input() ?: l), uniforms)
            } else {
                val masks = options.glasses.masks()
                uniforms += mapOf("uMode" to options.mode.ordinal, "uLeftMask" to masks.first, "uRightMask" to masks.second)
                uniforms += lensUniforms(options.lensProfile.left, "Left")
                uniforms += lensUniforms(options.lensProfile.right, "Right")
                passes.draw(StereoShaders.STEREO_OUTPUT, target, listOf(l, r), uniforms)
            }
            val diagnostics = if (input is FxStereoInput.Anaglyph) listOf(FxDiagnostic(
                "lossy-anaglyph-input", "Anaglyph input reconstructs approximate grayscale eyes; discarded eye colors cannot be recovered.")) else emptyList()
            return FxRenderResult.Success(diagnostics)
        } catch (error: IllegalArgumentException) {
            clearCache()
            return FxRenderResult.Failure("invalid-stereo-input", error.message ?: "Invalid stereo input")
        } catch (error: IllegalStateException) {
            clearCache()
            val message = error.message ?: "Stereo GLES rendering failed"
            val code = when {
                message.contains("budget", true) -> "resource-limit"
                message.contains("shader", true) || message.contains("program link", true) -> "shader-error"
                else -> "gles-error"
            }
            return FxRenderResult.Failure(code, message)
        } finally { state.restore() }
    }

    /** Convert any input to two distinct caller-owned eye targets. On failure an earlier target may have been written. */
    fun renderEyes(input: FxStereoInput, leftTarget: FxRenderTarget, rightTarget: FxRenderTarget): FxRenderResult {
        checkThread()
        if (closed || lost) return FxRenderResult.Failure("closed", "Stereo renderer is unavailable")
        if (leftTarget.framebufferName == rightTarget.framebufferName ||
            (leftTarget.attachedTextureName != null && leftTarget.attachedTextureName == rightTarget.attachedTextureName))
            return FxRenderResult.Failure("invalid-target", "Separate eyes require distinct framebuffers and attachments")
        validate(input, leftTarget)?.let { return it }
        validate(input, rightTarget)?.let { return it }
        val first = render(input, leftTarget, FxStereoOptions(FxStereoMode.FLAT_LEFT))
        if (first is FxRenderResult.Failure) return first
        return render(input, rightTarget, FxStereoOptions(FxStereoMode.FLAT_RIGHT))
    }

    /** Explicitly invalidate static-image caches, e.g. after in-place texture edits without a version change. */
    fun invalidate() { checkThread(); check(!closed && !lost); clearCache() }

    /** Call on the owning thread when the old EGL context is gone; never deletes names in a new context. */
    fun abandonAfterContextLoss() {
        check(Thread.currentThread() === ownerThread)
        lost = true
        preparedInput = null; left = null; right = null; depth = null; depthOptions = null
        pool.abandonAfterContextLoss(); passes.abandonAfterContextLoss()
    }

    fun diagnostics() = GlesFxDiagnostics(pool.allocatedBytes, passes.programCount(), capabilities.version,
        capabilities.shadingLanguage, capabilities.maxTextureSize)

    override fun close() {
        checkThread()
        if (closed) return
        if (!lost) {
            val state = GlesStateSnapshot()
            try { clearCache(); pool.releaseAll(); passes.close() } finally { state.restore() }
        }
        closed = true
    }

    private fun validate(input: FxStereoInput, target: FxRenderTarget): FxRenderResult.Failure? {
        val limit = capabilities.maxTextureSize
        if (target.width > limit || target.height > limit || input.textures().any { it.width > limit || it.height > limit })
            return FxRenderResult.Failure("texture-limit", "Stereo dimensions exceed GLES maximum texture size $limit")
        if (input.textures().any { it.target != FxTextureTarget.TEXTURE_2D })
            return FxRenderResult.Failure("unsupported-texture-target", "Stereo input requires GL_TEXTURE_2D")
        if (input.textures().any { it.name == target.attachedTextureName })
            return FxRenderResult.Failure("feedback-loop", "Stereo output must not overwrite an input texture")
        return null
    }

    private fun prepare(input: FxStereoInput) {
        if (preparedInput == input) return
        clearCache(); pool.trimFree()
        val (w, h) = input.eyeSize()
        left = pool.acquire(w, h); right = pool.acquire(w, h)
        val layout = when (input) {
            is FxStereoInput.Separate -> 0
            is FxStereoInput.SideBySide -> if (input.order == FxStereoOrder.PARALLEL) 1 else 2
            is FxStereoInput.Anaglyph -> 3
        }
        for ((eye, surface) in listOf(left!!, right!!).withIndex()) {
            val source = when (input) {
                is FxStereoInput.Separate -> if (eye == 0) input.left else input.right
                is FxStereoInput.SideBySide -> input.image
                is FxStereoInput.Anaglyph -> input.image
            }
            val lens = (input as? FxStereoInput.SideBySide)?.lensProfile?.let { if (eye == 0) it.left else it.right }
            val masks = (input as? FxStereoInput.Anaglyph)?.glasses?.masks() ?: FxAnaglyph.RED_CYAN.masks()
            val uniforms = mutableMapOf<String, Any>("uInput" to 0, "uLayout" to layout, "uEye" to eye,
                "uEyeSize" to floatArrayOf(w.toFloat(), h.toFloat()), "uHasLens" to if (lens == null) 0 else 1,
                "uMask" to if (eye == 0) masks.first else masks.second)
            uniforms += lensUniforms(lens ?: FxStereoLens(), "")
            passes.draw(StereoShaders.STEREO_NORMALIZE, surface.target(), listOf(source), uniforms)
        }
        preparedInput = input
    }

    private fun prepareDepth(options: FxStereoDepthOptions): FxSurface {
        if (depthOptions == options && depth != null) return depth!!
        depth?.let(pool::release); depth = null; depthOptions = null; pool.trimFree()
        val (w, h) = options.size(left!!.width, left!!.height)
        val map = pool.acquire(w, h).also { depth = it }
        passes.draw(StereoShaders.STEREO_DISPARITY, map.target(), listOf(left!!.input(), right!!.input()), mapOf(
            "uLeft" to 0, "uRight" to 1, "uRadius" to options.searchRadiusPixels,
            "uDepthTexel" to floatArrayOf(1f / w, 1f / h)))
        depthOptions = options
        return map
    }

    private fun clearCache() {
        listOfNotNull(left, right, depth).forEach(pool::release)
        preparedInput = null; left = null; right = null; depth = null; depthOptions = null
    }
    private fun checkThread() {
        check(Thread.currentThread() === ownerThread) { "Stereo renderer must use its creation thread" }
        check(lost || EGL14.eglGetCurrentContext() == context) { "Stereo renderer's EGL context is not current" }
    }
}
private fun lensUniforms(lens: FxStereoLens, suffix: String): Map<String, Any> = mapOf(
    "uLensCenter$suffix" to floatArrayOf(lens.centerX, lens.centerY),
    "uLens$suffix" to floatArrayOf(lens.k1, lens.k2, lens.scale),
)
private fun FxAnaglyph.masks(): Pair<FloatArray, FloatArray> = when (this) {
    FxAnaglyph.RED_CYAN -> floatArrayOf(1f, 0f, 0f) to floatArrayOf(0f, 1f, 1f)
    FxAnaglyph.RED_BLUE -> floatArrayOf(1f, 0f, 0f) to floatArrayOf(0f, 0f, 1f)
    FxAnaglyph.RED_GREEN -> floatArrayOf(1f, 0f, 0f) to floatArrayOf(0f, 1f, 0f)
    FxAnaglyph.GREEN_MAGENTA -> floatArrayOf(0f, 1f, 0f) to floatArrayOf(1f, 0f, 1f)
    FxAnaglyph.AMBER_BLUE -> floatArrayOf(1f, 1f, 0f) to floatArrayOf(0f, 0f, 1f)
}
