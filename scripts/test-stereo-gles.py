#!/usr/bin/env python3
"""Real GLES3 pbuffer pixel tests. Requires a working EGL driver; no Android app/ADB is needed.

On Android/Termux the system EGL loader is used. Else set INFINIFX_EGL_LIBRARY or
install an EGL implementation (Mesa software rendering is suitable for CI).
This exercises the shipped shaders, not the Kotlin host/lifecycle adapter.
"""
import ctypes as C
import ctypes.util
import os
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
I, U, F, P = C.c_int, C.c_uint, C.c_float, C.c_void_p

def sources():
    shaders = {}
    for name in ['FxShaders.kt', 'StereoShaders.kt']:
        text = (ROOT/'fx-gles/src/main/kotlin/org/infiniforge/fx/gles'/name).read_text()
        shaders.update(re.findall(r'const val (\w+) = """(.*?)"""', text, re.S))
    return {name: source.strip().replace('precision highp float;',
        'precision highp float;\n'+shaders['COLOR_HELPERS'], 1) for name,source in shaders.items()}

class GPU:
    def __init__(self):
        path = os.environ.get('INFINIFX_EGL_LIBRARY') or ('/system/lib64/libEGL.so' if Path('/system/lib64/libEGL.so').exists() else C.util.find_library('EGL'))
        if not path: raise RuntimeError('No EGL library found; set INFINIFX_EGL_LIBRARY')
        self.egl = C.CDLL(path)
        for name,args,result in [
            ('eglGetDisplay',[P],P),('eglInitialize',[P,C.POINTER(I),C.POINTER(I)],U),
            ('eglChooseConfig',[P,C.POINTER(I),C.POINTER(P),I,C.POINTER(I)],U),
            ('eglCreatePbufferSurface',[P,P,C.POINTER(I)],P),('eglCreateContext',[P,P,P,C.POINTER(I)],P),
            ('eglMakeCurrent',[P,P,P,P],U),('eglGetProcAddress',[C.c_char_p],P),
            ('eglDestroyContext',[P,P],U),('eglDestroySurface',[P,P],U),('eglTerminate',[P],U)]:
            fn=getattr(self.egl,name); fn.argtypes=args; fn.restype=result
        self.display=self.egl.eglGetDisplay(None)
        assert self.egl.eglInitialize(self.display,C.byref(I()),C.byref(I())), 'EGL initialization failed'
        attrs=(I*13)(0x3033,1,0x3040,0x40,0x3024,8,0x3023,8,0x3022,8,0x3021,8,0x3038)
        config=P();count=I()
        assert self.egl.eglChooseConfig(self.display,attrs,C.byref(config),1,C.byref(count)) and count.value
        self.surface=self.egl.eglCreatePbufferSurface(self.display,config,(I*5)(0x3057,128,0x3056,128,0x3038))
        self.context=self.egl.eglCreateContext(self.display,config,None,(I*3)(0x3098,3,0x3038))
        assert self.surface and self.context and self.egl.eglMakeCurrent(self.display,self.surface,self.surface,self.context)
        self.textures=[];self.fbos=[];self.programs=[]
        signatures={
            'glCreateShader':([U],U), 'glShaderSource':([U,I,C.POINTER(C.c_char_p),P],None),
            'glCompileShader':([U],None), 'glGetShaderiv':([U,U,C.POINTER(I)],None),
            'glGetShaderInfoLog':([U,I,P,C.c_char_p],None), 'glDeleteShader':([U],None),
            'glCreateProgram':([],U),'glAttachShader':([U,U],None),'glLinkProgram':([U],None),
            'glGetProgramiv':([U,U,C.POINTER(I)],None),'glGetProgramInfoLog':([U,I,P,C.c_char_p],None),
            'glDeleteProgram':([U],None),'glUseProgram':([U],None),
            'glGenTextures':([I,C.POINTER(U)],None),'glDeleteTextures':([I,C.POINTER(U)],None),
            'glBindTexture':([U,U],None),'glTexParameteri':([U,U,I],None),
            'glTexImage2D':([U,I,I,I,I,I,U,U,P],None),'glActiveTexture':([U],None),
            'glGenFramebuffers':([I,C.POINTER(U)],None),'glDeleteFramebuffers':([I,C.POINTER(U)],None),
            'glBindFramebuffer':([U,U],None),'glFramebufferTexture2D':([U,U,U,U,I],None),
            'glCheckFramebufferStatus':([U],U),'glViewport':([I,I,I,I],None),
            'glGetUniformLocation':([U,C.c_char_p],I),'glUniform1i':([I,I],None),'glUniform1f':([I,F],None),
            'glUniform2fv':([I,I,C.POINTER(F)],None),'glUniform3fv':([I,I,C.POINTER(F)],None),
            'glUniform4fv':([I,I,C.POINTER(F)],None),'glDrawArrays':([U,I,I],None),
            'glReadPixels':([I,I,I,I,U,U,P],None),'glGetError':([],U),'glGetString':([U],C.c_char_p),
        }
        for name,(args,result) in signatures.items():
            address=self.egl.eglGetProcAddress(name.encode());assert address,name
            setattr(self,name,C.CFUNCTYPE(result,*args)(address))
        print(self.glGetString(0x1F02).decode(), self.glGetString(0x1F01).decode())
        self.shader_sources=sources()
    def program(self,name):
        shaders=[]
        for kind,source in [(0x8B31,self.shader_sources['VERTEX']),(0x8B30,self.shader_sources[name])]:
            shader=self.glCreateShader(kind);data=C.c_char_p(source.encode())
            self.glShaderSource(shader,1,C.byref(data),None);self.glCompileShader(shader)
            ok=I();self.glGetShaderiv(shader,0x8B81,C.byref(ok))
            log=C.create_string_buffer(16384);self.glGetShaderInfoLog(shader,len(log),None,log)
            assert ok.value, name+': '+log.value.decode()
            shaders.append(shader)
        program=self.glCreateProgram()
        for shader in shaders:self.glAttachShader(program,shader)
        self.glLinkProgram(program);ok=I();self.glGetProgramiv(program,0x8B82,C.byref(ok))
        log=C.create_string_buffer(16384);self.glGetProgramInfoLog(program,len(log),None,log)
        assert ok.value,name+': '+log.value.decode()
        for shader in shaders:self.glDeleteShader(shader)
        self.programs.append(program);return program
    def image(self,w,h,pixels=None):
        tex=U();self.glGenTextures(1,C.byref(tex));self.textures.append(tex.value)
        self.glBindTexture(0x0DE1,tex.value)
        for key,value in [(0x2801,0x2601),(0x2800,0x2601),(0x2802,0x812F),(0x2803,0x812F)]:self.glTexParameteri(0x0DE1,key,value)
        data=(C.c_ubyte*len(pixels))(*pixels) if pixels is not None else None
        self.glTexImage2D(0x0DE1,0,0x8058,w,h,0,0x1908,0x1401,data)
        fbo=U();self.glGenFramebuffers(1,C.byref(fbo));self.fbos.append(fbo.value)
        self.glBindFramebuffer(0x8D40,fbo.value);self.glFramebufferTexture2D(0x8D40,0x8CE0,0x0DE1,tex.value,0)
        assert self.glCheckFramebufferStatus(0x8D40)==0x8CD5
        return tex.value,fbo.value,w,h
    def draw(self,program,images,target,uniforms):
        self.glBindFramebuffer(0x8D40,target[1]);self.glViewport(0,0,target[2],target[3]);self.glUseProgram(program)
        for n,image in enumerate(images):self.glActiveTexture(0x84C0+n);self.glBindTexture(0x0DE1,image[0])
        defaults={'uAlphaMode0':2,'uAlphaMode1':2,'uColorEncoding0':1,'uColorEncoding1':1,
            'uOutputAlphaMode':2,'uOutputColorEncoding':1,'uOrientation0':0,'uUvRect0':(0.,0.,1.,1.),
            'uFit':(1.,1.),'uLeft':0,'uRight':1,'uDepth':2,'uInput':0,'uHasLens':0,
            'uLensCenter':(.5,.5),'uLens':(0.,0.,1.),'uLensCenterLeft':(.5,.5),'uLensCenterRight':(.5,.5),
            'uLensLeft':(0.,0.,1.),'uLensRight':(0.,0.,1.),'uLeftMask':(1.,0.,0.),'uRightMask':(0.,1.,1.)}
        defaults.update(uniforms)
        for key,value in defaults.items():
            loc=self.glGetUniformLocation(program,key.encode())
            if loc<0:continue
            if isinstance(value,int):self.glUniform1i(loc,value)
            elif isinstance(value,float):self.glUniform1f(loc,value)
            else:getattr(self,'glUniform%dfv'%len(value))(loc,1,(F*len(value))(*value))
        self.glDrawArrays(4,0,3)
        error=self.glGetError();assert error==0,hex(error)
        data=(C.c_ubyte*(target[2]*target[3]*4))();self.glReadPixels(0,0,target[2],target[3],0x1908,0x1401,data)
        assert self.glGetError()==0
        return bytes(data)
    def close(self):
        for p in self.programs:self.glDeleteProgram(p)
        for f in self.fbos:self.glDeleteFramebuffers(1,C.byref(U(f)))
        for t in self.textures:self.glDeleteTextures(1,C.byref(U(t)))
        self.egl.eglMakeCurrent(self.display,None,None,None)
        self.egl.eglDestroyContext(self.display,self.context);self.egl.eglDestroySurface(self.display,self.surface)
        self.egl.eglTerminate(self.display)

def solid(w,h,color):return list(color)*(w*h)
def pixel(data,w,x,y):return tuple(data[(y*w+x)*4:(y*w+x+1)*4])
def near(actual,expected,tolerance=2):assert max(abs(a-b) for a,b in zip(actual,expected))<=tolerance,(actual,expected)

def run(g):
    programs={n:g.program(n) for n in ['STEREO_NORMALIZE','STEREO_OUTPUT','STEREO_DISPARITY','STEREO_VIEWPOINT']}
    normalize,output,disparity,view=(programs[n] for n in programs)
    l=g.image(16,8,solid(16,8,(255,0,0,255)));r=g.image(16,8,solid(16,8,(0,255,255,255)))
    packed=g.image(32,8)
    for mode,expected in [(3,((255,0,0,255),(0,255,255,255))),(4,((0,255,255,255),(255,0,0,255))),(5,((255,0,0,255),(0,255,255,255)))]:
        data=g.draw(output,[l,r],packed,{'uMode':mode})
        near(pixel(data,32,4,4),expected[0]);near(pixel(data,32,28,4),expected[1])
        for eye in (0,1):
            restored=g.image(16,8)
            decoded=g.draw(normalize,[packed],restored,{'uLayout':2 if mode==4 else 1,'uEye':eye,'uEyeSize':(16.,8.),'uMask':(1.,0.,0.)})
            near(pixel(decoded,16,8,4),(255,0,0,255) if eye==0 else (0,255,255,255))
    # Saturated, opposite eyes must never bleed across the packed seam with LINEAR sampling.
    g.draw(output,[l,r],packed,{'uMode':3})
    decoded=g.draw(normalize,[packed],g.image(16,8),{'uLayout':1,'uEye':0,'uEyeSize':(16.,8.),'uMask':(1.,0.,0.)})
    near(pixel(decoded,16,15,4),(255,0,0,255))
    for mode,expected in [(0,(255,0,0,255)),(1,(0,255,255,255)),(2,(255,255,255,255))]:
        data=g.draw(output,[l,r],g.image(16,8),{'uMode':mode});near(pixel(data,16,8,4),expected)
    # Anaglyph input is explicitly grayscale recovery, including all supported glasses masks.
    for mask in [(1.,0.,0.),(0.,1.,1.),(0.,1.,0.),(1.,0.,1.),(1.,1.,0.),(0.,0.,1.)]:
        color=g.image(16,8,solid(16,8,tuple(int(v*255) for v in mask)+(255,)))
        data=g.draw(normalize,[color],g.image(16,8),{'uLayout':3,'uEye':0,'uEyeSize':(16.,8.),'uMask':mask})
        near(pixel(data,16,8,4),(255,255,255,255))
    # Texture crops and rotations are applied before unpacking and retain logical eye order.
    cropped=g.draw(normalize,[packed],g.image(16,8),{'uLayout':0,'uEye':0,'uEyeSize':(16.,8.),'uUvRect0':(.5,0.,.5,1.),'uMask':(1.,0.,0.)})
    near(pixel(cropped,16,8,4),(0,255,255,255))
    rotated_source=g.image(2,2,[255,0,0,255, 0,255,0,255, 0,0,255,255, 255,255,255,255])
    rotated=g.draw(normalize,[rotated_source],g.image(2,2),{'uLayout':0,'uEye':0,'uEyeSize':(2.,2.),'uOrientation0':90,'uMask':(1.,0.,0.)})
    near(pixel(rotated,2,0,0),(0,0,255,255));near(pixel(rotated,2,1,1),(0,255,0,255))
    # Forward radial output and inverse input agree on a smooth fixture away from clipped edges.
    gradient=g.image(64,32,[v for y in range(32) for x in range(64) for v in (30+x*3,40+y*5,90,255)])
    warped=g.image(128,32)
    g.draw(output,[gradient,gradient],warped,{'uMode':5,'uLensLeft':(.8,.2,.9),'uLensRight':(.8,.2,.9)})
    recovered=g.draw(normalize,[warped],g.image(64,32),{'uLayout':1,'uEye':0,'uEyeSize':(64.,32.),'uHasLens':1,'uLens':(.8,.2,.9),'uMask':(1.,0.,0.)})
    for x,y in [(16,8),(32,16),(48,24)]:near(pixel(recovered,64,x,y),(30+x*3,40+y*5,90,255),3)
    print('PASS packing, anaglyph masks, seam handling, crop, orientation and radial lens round trip')
    # Signed disparity of a translated deterministic texture; sample away from occluded boundaries.
    w=h=64;shift=6
    def color(x,y):
        value=35+((x*73+y*37+x*y*11)%180)
        return (value,value,value,255)
    left=g.image(w,h,[v for y in range(h) for x in range(w) for v in color(x,y)])
    right=g.image(w,h,[v for y in range(h) for x in range(w) for v in color(min(x+shift,w-1),y)])
    depth=g.image(w,h)
    data=g.draw(disparity,[left,right],depth,{'uRadius':12,'uDepthTexel':(1./w,1./h)})
    measured=pixel(data,w,32,32)
    assert abs((measured[0]-128)/127*12-shift)<.2,measured
    assert abs((measured[1]-128)/127*12+shift)<.2,measured
    target=g.image(w,h)
    for t,expected in [(0.,left),(1.,right)]:
        actual=g.draw(view,[left,right,depth],target,{'uPosition':t,'uRangeUv':12./w})
        near(pixel(actual,w,32,32),color(32 if t==0 else 32+shift,32))
    actual=g.draw(view,[left,right,depth],target,{'uPosition':.5,'uRangeUv':12./w})
    near(pixel(actual,w,32,32),color(35,32),3)
    print('PASS bidirectional signed disparity and depth-warped intermediate viewpoint/endpoints')
    # Preserve premultiplied transparency and explicitly convert to opaque output.
    transparent=g.image(8,8,solid(8,8,(64,0,0,128)))
    actual=g.draw(output,[transparent,transparent],g.image(8,8),{'uMode':0})
    near(pixel(actual,8,4,4),(64,0,0,128))
    actual=g.draw(output,[l,r],g.image(8,8),{'uMode':0,'uFit':(1.,.5),'uOutputAlphaMode':0})
    near(pixel(actual,8,4,0),(0,0,0,255))
    print('PASS alpha representation and opaque letterboxing')

if __name__=='__main__':
    gpu=GPU()
    try:run(gpu)
    finally:gpu.close()
