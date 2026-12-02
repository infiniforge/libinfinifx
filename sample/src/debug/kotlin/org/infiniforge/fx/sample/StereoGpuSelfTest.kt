package org.infiniforge.fx.sample

import android.opengl.EGL14
import android.opengl.GLES30 as GL
import org.infiniforge.fx.api.*
import org.infiniforge.fx.gles.*
import java.nio.ByteBuffer
import kotlin.math.abs

/** Optional headless Android API integration test; runs from the debug APK via app_process. */
object StereoGpuSelfTest {
    @JvmStatic fun main(args: Array<String>) {
        Thread.setDefaultUncaughtExceptionHandler { _, error -> error.printStackTrace(System.err); kotlin.system.exitProcess(1) }
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display,IntArray(2),0,IntArray(2),0))
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1); val count = IntArray(1)
        check(EGL14.eglChooseConfig(display,intArrayOf(EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RENDERABLE_TYPE,0x40,EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,
            EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_NONE),0,configs,0,1,count,0) && count[0]>0)
        val context = EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,3,EGL14.EGL_NONE),0)
        val surface = EGL14.eglCreatePbufferSurface(display,configs[0],intArrayOf(EGL14.EGL_WIDTH,64,EGL14.EGL_HEIGHT,64,EGL14.EGL_NONE),0)
        check(EGL14.eglMakeCurrent(display,surface,surface,context))
        try {
            println("GPU: ${GL.glGetString(GL.GL_RENDERER)} / ${GL.glGetString(GL.GL_VERSION)}")
            run()
        } finally {
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display,surface); EGL14.eglDestroyContext(display,context); EGL14.eglTerminate(display)
        }
    }
    private fun run() {
        val owned = mutableListOf<FxRenderTarget>()
        fun target(w: Int=16,h: Int=8): FxRenderTarget {
            val tex=IntArray(1); val fbo=IntArray(1)
            GL.glGenTextures(1,tex,0);GL.glBindTexture(GL.GL_TEXTURE_2D,tex[0])
            for (p in listOf(GL.GL_TEXTURE_MIN_FILTER,GL.GL_TEXTURE_MAG_FILTER)) GL.glTexParameteri(GL.GL_TEXTURE_2D,p,GL.GL_NEAREST)
            GL.glTexImage2D(GL.GL_TEXTURE_2D,0,GL.GL_RGBA8,w,h,0,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,null)
            GL.glGenFramebuffers(1,fbo,0);GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,fbo[0])
            GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER,GL.GL_COLOR_ATTACHMENT0,GL.GL_TEXTURE_2D,tex[0],0)
            check(GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER)==GL.GL_FRAMEBUFFER_COMPLETE)
            return FxRenderTarget(fbo[0],w,h,tex[0]).also(owned::add)
        }
        fun paint(t: FxRenderTarget,r: Float,g: Float,b: Float) {
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,t.framebufferName);GL.glDisable(GL.GL_SCISSOR_TEST)
            GL.glColorMask(true,true,true,true);GL.glClearColor(r,g,b,1f);GL.glClear(GL.GL_COLOR_BUFFER_BIT)
        }
        fun texture(t: FxRenderTarget) = FxTexture(t.attachedTextureName!!,t.width,t.height,sampling=FxSampling.NEAREST)
        fun pixel(t: FxRenderTarget,x: Int=t.width/2,y: Int=t.height/2): List<Int> {
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,t.framebufferName)
            val bytes=ByteBuffer.allocateDirect(4);GL.glReadPixels(x,y,1,1,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,bytes)
            check(GL.glGetError()==GL.GL_NO_ERROR)
            return List(4) { bytes[it].toInt() and 255 }
        }
        fun near(actual: List<Int>,expected: List<Int>) { check(actual.zip(expected).all { abs(it.first-it.second)<=2 }) { "$actual != $expected" } }
        fun ok(result: FxRenderResult) { check(result is FxRenderResult.Success) { result.toString() } }
        val left=target();val right=target();val out=target();val packed=target(32,8)
        paint(left,1f,0f,0f);paint(right,0f,1f,1f)
        val input=FxStereoInput.Separate(texture(left),texture(right))
        val renderer=GlesStereoRenderer()
        val capture=GlesStereoFramePairer()
        try {
            for (mode in FxStereoMode.entries) {
                val destination=if (mode in listOf(FxStereoMode.PARALLEL,FxStereoMode.CROSS_EYE,FxStereoMode.CARDBOARD)) packed else out
                ok(renderer.render(input,destination,FxStereoOptions(mode)))
                check(GL.glGetError()==GL.GL_NO_ERROR)
            }
            check(renderer.renderEyes(input,out,right) is FxRenderResult.Failure)
            check(renderer.render(input,left) is FxRenderResult.Failure)
            val a=target();val b=target()
            ok(renderer.renderEyes(input,a,b));near(pixel(a),listOf(255,0,0,255));near(pixel(b),listOf(0,255,255,255))
            val frozenBytes=renderer.diagnostics().allocatedTextureBytes
            repeat(10) { ok(renderer.render(input,out)) }
            check(renderer.diagnostics().allocatedTextureBytes==frozenBytes)
            paint(left,0f,0f,1f)
            ok(renderer.render(input,out));near(pixel(out),listOf(255,0,0,255)) // explicitly cached version 0
            ok(renderer.render(input.copy(contentVersion=1),out));near(pixel(out),listOf(0,0,255,255))
            paint(left,1f,0f,0f);renderer.invalidate()
            ok(renderer.render(input.copy(contentVersion=1),out));near(pixel(out),listOf(255,0,0,255))
            paint(out,0f,1f,0f)
            ok(renderer.render(input,out.copy(viewport=FxRect(.25f,.25f,.75f,.75f))))
            near(pixel(out,0,0),listOf(0,255,0,255));near(pixel(out),listOf(255,0,0,255))
            val shared=target();paint(shared,1f,0f,0f)
            check(capture.capture(0,FxStereoEye.LEFT,texture(shared)) is GlesStereoCapture.Pending)
            paint(shared,0f,1f,1f)
            val pair=capture.capture(1,FxStereoEye.RIGHT,texture(shared)) as GlesStereoCapture.Ready
            // The core reuses one texture: prior left-eye pixels must survive its overwrite.
            ok(renderer.renderEyes(pair.input,a,b));near(pixel(a),listOf(255,0,0,255));near(pixel(b),listOf(0,255,255,255))
            check(capture.capture(1,FxStereoEye.LEFT,texture(shared)) is GlesStereoCapture.Pending)
            capture.reset()
            check(capture.capture(5,FxStereoEye.LEFT,texture(shared)) is GlesStereoCapture.Pending)
            check(capture.capture(7,FxStereoEye.RIGHT,texture(shared)) is GlesStereoCapture.Pending)
            check(capture.capture(8,FxStereoEye.LEFT,texture(shared)) is GlesStereoCapture.Ready)
            // Exercise cache allocation and all three texture units while preserving caller state.
            fun stateInt(name: Int)=IntArray(1).also { GL.glGetIntegerv(name,it,0) }[0]
            val bindings=listOf(left,right,shared).map { it.attachedTextureName!! }
            bindings.forEachIndexed { i,name -> GL.glActiveTexture(GL.GL_TEXTURE0+i);GL.glBindTexture(GL.GL_TEXTURE_2D,name) }
            GL.glActiveTexture(GL.GL_TEXTURE5);GL.glEnable(GL.GL_BLEND);GL.glEnable(GL.GL_SCISSOR_TEST)
            GL.glScissor(1,2,3,4);GL.glViewport(2,3,4,5)
            GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER,a.framebufferName);GL.glBindFramebuffer(GL.GL_READ_FRAMEBUFFER,b.framebufferName)
            ok(renderer.render(input.copy(contentVersion=2),out,FxStereoOptions(FxStereoMode.VIEWPOINT)))
            check(stateInt(GL.GL_ACTIVE_TEXTURE)==GL.GL_TEXTURE5)
            check(stateInt(GL.GL_DRAW_FRAMEBUFFER_BINDING)==a.framebufferName && stateInt(GL.GL_READ_FRAMEBUFFER_BINDING)==b.framebufferName)
            check(GL.glIsEnabled(GL.GL_BLEND) && GL.glIsEnabled(GL.GL_SCISSOR_TEST))
            check(IntArray(4).also { GL.glGetIntegerv(GL.GL_VIEWPORT,it,0) }.toList()==listOf(2,3,4,5))
            check(IntArray(4).also { GL.glGetIntegerv(GL.GL_SCISSOR_BOX,it,0) }.toList()==listOf(1,2,3,4))
            bindings.forEachIndexed { i,name -> GL.glActiveTexture(GL.GL_TEXTURE0+i);check(stateInt(GL.GL_TEXTURE_BINDING_2D)==name) }
            GL.glBindTexture(GL.GL_TEXTURE_2D,left.attachedTextureName!!)
            check(IntArray(1).also { GL.glGetTexParameteriv(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,it,0) }[0]==GL.GL_NEAREST)
            check(GL.glGetError()==GL.GL_NO_ERROR)
            println("PASS Kotlin renderer: formats, feedback protection, versioned caches, viewport, frame capture, GL state and resource reuse")
        } finally {
            capture.close();renderer.close()
            owned.forEach { GL.glDeleteFramebuffers(1,intArrayOf(it.framebufferName),0);GL.glDeleteTextures(1,intArrayOf(it.attachedTextureName!!),0) }
        }
    }
}
