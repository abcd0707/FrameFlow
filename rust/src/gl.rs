#![allow(non_camel_case_types, non_snake_case, dead_code)]

use std::ffi::{c_char, c_int, c_void};
use std::ptr::{null, null_mut};

use crate::sys::ANativeWindow;

type EGLDisplay = *mut c_void;
type EGLConfig = *mut c_void;
type EGLSurface = *mut c_void;
type EGLContext = *mut c_void;
type EGLBoolean = u32;
type EGLint = i32;
type GLuint = u32;

const EGL_FALSE: EGLBoolean = 0;
const EGL_TRUE: EGLBoolean = 1;
const EGL_NO_DISPLAY: EGLDisplay = null_mut();
const EGL_NO_CONTEXT: EGLContext = null_mut();
const EGL_NO_SURFACE: EGLSurface = null_mut();
const EGL_DEFAULT_DISPLAY: *mut c_void = null_mut();
const EGL_NONE: EGLint = 0x3038;
const EGL_SURFACE_TYPE: EGLint = 0x3033;
const EGL_WINDOW_BIT: EGLint = 0x0004;
const EGL_RENDERABLE_TYPE: EGLint = 0x3040;
const EGL_OPENGL_ES2_BIT: EGLint = 0x0004;
const EGL_RED_SIZE: EGLint = 0x3024;
const EGL_GREEN_SIZE: EGLint = 0x3023;
const EGL_BLUE_SIZE: EGLint = 0x3022;
const EGL_RECORDABLE_ANDROID: EGLint = 0x3142;
const EGL_CONTEXT_CLIENT_VERSION: EGLint = 0x3098;

const GL_TEXTURE_EXTERNAL_OES: u32 = 0x8D65;
const GL_TEXTURE_MIN_FILTER: u32 = 0x2801;
const GL_TEXTURE_MAG_FILTER: u32 = 0x2800;
const GL_TEXTURE_WRAP_S: u32 = 0x2802;
const GL_TEXTURE_WRAP_T: u32 = 0x2803;
const GL_LINEAR: i32 = 0x2601;
const GL_CLAMP_TO_EDGE: i32 = 0x812F;
const GL_FLOAT: u32 = 0x1406;
const GL_TRIANGLE_STRIP: u32 = 0x0005;
const GL_VERTEX_SHADER: u32 = 0x8B31;
const GL_FRAGMENT_SHADER: u32 = 0x8B30;
const GL_COMPILE_STATUS: u32 = 0x8B81;
const GL_LINK_STATUS: u32 = 0x8B82;
const GL_COLOR_BUFFER_BIT: u32 = 0x4000;
const GL_TEXTURE0: u32 = 0x84C0;
const GL_FALSE: u8 = 0;

#[link(name = "EGL")]
extern "C" {
    fn eglGetDisplay(display_id: *mut c_void) -> EGLDisplay;
    fn eglInitialize(dpy: EGLDisplay, major: *mut EGLint, minor: *mut EGLint) -> EGLBoolean;
    fn eglTerminate(dpy: EGLDisplay) -> EGLBoolean;
    fn eglChooseConfig(
        dpy: EGLDisplay,
        attribs: *const EGLint,
        configs: *mut EGLConfig,
        config_size: EGLint,
        num_config: *mut EGLint,
    ) -> EGLBoolean;
    fn eglCreateWindowSurface(
        dpy: EGLDisplay,
        config: EGLConfig,
        win: *mut ANativeWindow,
        attribs: *const EGLint,
    ) -> EGLSurface;
    fn eglCreateContext(
        dpy: EGLDisplay,
        config: EGLConfig,
        share_context: EGLContext,
        attribs: *const EGLint,
    ) -> EGLContext;
    fn eglMakeCurrent(
        dpy: EGLDisplay,
        draw: EGLSurface,
        read: EGLSurface,
        ctx: EGLContext,
    ) -> EGLBoolean;
    fn eglSwapBuffers(dpy: EGLDisplay, surface: EGLSurface) -> EGLBoolean;
    fn eglDestroySurface(dpy: EGLDisplay, surface: EGLSurface) -> EGLBoolean;
    fn eglDestroyContext(dpy: EGLDisplay, ctx: EGLContext) -> EGLBoolean;
    fn eglGetError() -> EGLint;
    fn eglPresentationTimeANDROID(dpy: EGLDisplay, surface: EGLSurface, time: i64) -> EGLBoolean;
}

#[link(name = "GLESv2")]
extern "C" {
    fn glGenTextures(n: i32, textures: *mut GLuint);
    fn glDeleteTextures(n: i32, textures: *const GLuint);
    fn glBindTexture(target: u32, texture: GLuint);
    fn glTexParameteri(target: u32, pname: u32, param: i32);
    fn glActiveTexture(texture: u32);
    fn glCreateShader(shader_type: u32) -> GLuint;
    fn glShaderSource(
        shader: GLuint,
        count: i32,
        string: *const *const c_char,
        length: *const i32,
    );
    fn glCompileShader(shader: GLuint);
    fn glGetShaderiv(shader: GLuint, pname: u32, params: *mut i32);
    fn glGetShaderInfoLog(
        shader: GLuint,
        buf_size: i32,
        length: *mut i32,
        info_log: *mut c_char,
    );
    fn glCreateProgram() -> GLuint;
    fn glAttachShader(program: GLuint, shader: GLuint);
    fn glLinkProgram(program: GLuint);
    fn glGetProgramiv(program: GLuint, pname: u32, params: *mut i32);
    fn glGetProgramInfoLog(
        program: GLuint,
        buf_size: i32,
        length: *mut i32,
        info_log: *mut c_char,
    );
    fn glDeleteShader(shader: GLuint);
    fn glDeleteProgram(program: GLuint);
    fn glUseProgram(program: GLuint);
    fn glGetAttribLocation(program: GLuint, name: *const c_char) -> i32;
    fn glGetUniformLocation(program: GLuint, name: *const c_char) -> i32;
    fn glUniformMatrix4fv(
        location: i32,
        count: i32,
        transpose: u8,
        value: *const f32,
    );
    fn glUniform1i(location: i32, v0: i32);
    fn glVertexAttribPointer(
        index: u32,
        size: i32,
        type_: u32,
        normalized: u8,
        stride: i32,
        pointer: *const c_void,
    );
    fn glEnableVertexAttribArray(index: u32);
    fn glDisableVertexAttribArray(index: u32);
    fn glViewport(x: i32, y: i32, width: i32, height: i32);
    fn glClearColor(r: f32, g: f32, b: f32, a: f32);
    fn glClear(mask: u32);
    fn glDrawArrays(mode: u32, first: i32, count: i32);
    fn glFinish();
}

const VERTEX_SHADER: &str = r#"
attribute vec4 aPosition;
attribute vec4 aTextureCoord;
uniform mat4 uTexMatrix;
varying vec2 vTexCoord;
void main() {
    gl_Position = aPosition;
    vTexCoord = (uTexMatrix * aTextureCoord).xy;
}
"#;

const FRAGMENT_SHADER: &str = r#"
#extension GL_OES_EGL_image_external : require
precision mediump float;
varying vec2 vTexCoord;
uniform samplerExternalOES sTexture;
void main() {
    gl_FragColor = texture2D(sTexture, vTexCoord);
}
"#;

pub struct GlContext {
    display: EGLDisplay,
    surface: EGLSurface,
    context: EGLContext,
    program: GLuint,
    texture: GLuint,
    a_position: u32,
    a_texture: u32,
    u_matrix: i32,
    u_texture: i32,
    alive: bool,
}

impl GlContext {
    pub fn new(window: *mut ANativeWindow, width: i32, height: i32) -> Result<GlContext, String> {
        unsafe {
            let display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
            if display == EGL_NO_DISPLAY {
                return Err("无法获取 EGL 显示".to_string());
            }
            let (mut major, mut minor) = (0, 0);
            if eglInitialize(display, &mut major, &mut minor) != EGL_TRUE {
                return Err(format!("EGL 初始化失败（0x{:x}）", eglGetError()));
            }

            let mut configs: [EGLConfig; 1] = [std::ptr::null_mut()];
            let mut num_config: EGLint = 0;
            let base_attribs: [EGLint; 9] = [
                EGL_SURFACE_TYPE,
                EGL_WINDOW_BIT,
                EGL_RENDERABLE_TYPE,
                EGL_OPENGL_ES2_BIT,
                EGL_RED_SIZE,
                8,
                EGL_GREEN_SIZE,
                8,
                EGL_NONE,
            ];
            let recordable_attribs: [EGLint; 17] = [
                EGL_SURFACE_TYPE,
                EGL_WINDOW_BIT,
                EGL_RENDERABLE_TYPE,
                EGL_OPENGL_ES2_BIT,
                EGL_RED_SIZE,
                8,
                EGL_GREEN_SIZE,
                8,
                EGL_BLUE_SIZE,
                8,
                EGL_RECORDABLE_ANDROID,
                1,
                EGL_NONE,
                0,
                0,
                0,
                0,
            ];
            let mut chosen: Option<EGLConfig> = None;
            for attribs in [&recordable_attribs[..], &base_attribs[..]] {
                num_config = 0;
                if eglChooseConfig(
                    display,
                    attribs.as_ptr(),
                    configs.as_mut_ptr(),
                    1,
                    &mut num_config,
                ) == EGL_TRUE
                    && num_config > 0
                {
                    chosen = Some(configs[0]);
                    break;
                }
            }
            let config = match chosen {
                Some(c) => c,
                None => {
                    eglTerminate(display);
                    return Err(format!("没有可用的 EGL 配置（0x{:x}）", eglGetError()));
                }
            };

            let ctx_attribs: [EGLint; 3] = [EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE];
            let context = eglCreateContext(display, config, EGL_NO_CONTEXT, ctx_attribs.as_ptr());
            if context == EGL_NO_CONTEXT {
                eglTerminate(display);
                return Err(format!("创建 GL 上下文失败（0x{:x}）", eglGetError()));
            }
            let surface_attribs: [EGLint; 1] = [EGL_NONE];
            let surface =
                eglCreateWindowSurface(display, config, window, surface_attribs.as_ptr());
            if surface == EGL_NO_SURFACE {
                let e = eglGetError();
                eglDestroyContext(display, context);
                eglTerminate(display);
                return Err(format!("创建编码器输入画布失败（0x{:x}）", e));
            }
            if eglMakeCurrent(display, surface, surface, context) != EGL_TRUE {
                let e = eglGetError();
                eglDestroySurface(display, surface);
                eglDestroyContext(display, context);
                eglTerminate(display);
                return Err(format!("绑定 GL 上下文失败（0x{:x}）", e));
            }
            glViewport(0, 0, width, height);
            glClearColor(0.0, 0.0, 0.0, 1.0);

            let mut texture: GLuint = 0;
            glGenTextures(1, &mut texture);
            if texture == 0 {
                return Err("创建 GL 纹理失败".to_string());
            }
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

            let vs = compile_shader(GL_VERTEX_SHADER, VERTEX_SHADER)?;
            let fs = compile_shader(GL_FRAGMENT_SHADER, FRAGMENT_SHADER)?;
            let program = glCreateProgram();
            if program == 0 {
                glDeleteShader(vs);
                glDeleteShader(fs);
                return Err("创建着色器程序失败".to_string());
            }
            glAttachShader(program, vs);
            glAttachShader(program, fs);
            glLinkProgram(program);
            let mut linked: i32 = 0;
            glGetProgramiv(program, GL_LINK_STATUS, &mut linked);
            glDeleteShader(vs);
            glDeleteShader(fs);
            if linked == 0 {
                let log = program_log(program);
                glDeleteProgram(program);
                return Err(format!("着色器链接失败：{log}"));
            }
            let a_position = glGetAttribLocation(program, c"aPosition".as_ptr());
            let a_texture = glGetAttribLocation(program, c"aTextureCoord".as_ptr());
            let u_matrix = glGetUniformLocation(program, c"uTexMatrix".as_ptr());
            let u_texture = glGetUniformLocation(program, c"sTexture".as_ptr());
            if a_position < 0 || a_texture < 0 || u_matrix < 0 || u_texture < 0 {
                glDeleteProgram(program);
                return Err("着色器变量缺失".to_string());
            }
            Ok(GlContext {
                display,
                surface,
                context,
                program,
                texture,
                a_position: a_position as u32,
                a_texture: a_texture as u32,
                u_matrix,
                u_texture,
                alive: true,
            })
        }
    }

    pub fn texture_id(&self) -> u32 {
        self.texture
    }

    /// 把 OES 纹理画满整个编码器输入画布。transform 来自 SurfaceTexture。
    /// rotation_degrees 为需要顺时针旋转的角度，旋转在裁剪空间里做，
    /// 目标画布尺寸已经按显示方向计算，因此旋转后画面正好铺满、不会被拉伸。
    pub fn draw(&self, transform: &[f32; 16], rotation_degrees: i32) {
        const BASE_POSITIONS: [f32; 8] = [-1.0, -1.0, 1.0, -1.0, -1.0, 1.0, 1.0, 1.0];
        const TEX_COORDS: [f32; 8] = [0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 1.0, 1.0];
        // 屏幕坐标 y 轴向上，视觉上的顺时针旋转对应数学上的 -angle。
        let (sin_a, cos_a) = (-(rotation_degrees as f32).to_radians()).sin_cos();
        let mut positions = [0f32; 8];
        let mut i = 0;
        while i < 4 {
            let x = BASE_POSITIONS[i * 2];
            let y = BASE_POSITIONS[i * 2 + 1];
            positions[i * 2] = x * cos_a - y * sin_a;
            positions[i * 2 + 1] = x * sin_a + y * cos_a;
            i += 1;
        }
        unsafe {
            glUseProgram(self.program);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_EXTERNAL_OES, self.texture);
            glUniform1i(self.u_texture, 0);
            glUniformMatrix4fv(self.u_matrix, 1, GL_FALSE, transform.as_ptr());
            glClear(GL_COLOR_BUFFER_BIT);
            glVertexAttribPointer(
                self.a_position,
                2,
                GL_FLOAT,
                GL_FALSE,
                0,
                positions.as_ptr() as *const c_void,
            );
            glVertexAttribPointer(
                self.a_texture,
                2,
                GL_FLOAT,
                GL_FALSE,
                0,
                TEX_COORDS.as_ptr() as *const c_void,
            );
            glEnableVertexAttribArray(self.a_position);
            glEnableVertexAttribArray(self.a_texture);
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
            glDisableVertexAttribArray(self.a_position);
            glDisableVertexAttribArray(self.a_texture);
        }
    }

    pub fn present(&self, timestamp_ns: i64) -> Result<(), String> {
        unsafe {
            eglPresentationTimeANDROID(self.display, self.surface, timestamp_ns.max(0));
            if eglSwapBuffers(self.display, self.surface) != EGL_TRUE {
                return Err(format!("提交视频帧失败（0x{:x}）", eglGetError()));
            }
        }
        Ok(())
    }
}

impl Drop for GlContext {
    fn drop(&mut self) {
        if !self.alive {
            return;
        }
        self.alive = false;
        unsafe {
            glFinish();
            glDeleteTextures(1, &self.texture);
            glDeleteProgram(self.program);
            eglMakeCurrent(self.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            eglDestroySurface(self.display, self.surface);
            eglDestroyContext(self.display, self.context);
            eglTerminate(self.display);
        }
    }
}

unsafe fn compile_shader(kind: u32, source: &str) -> Result<GLuint, String> {
    let shader = glCreateShader(kind);
    if shader == 0 {
        return Err("创建着色器失败".to_string());
    }
    let src = source.as_ptr() as *const c_char;
    let len = source.len() as i32;
    glShaderSource(shader, 1, &src, &len);
    glCompileShader(shader);
    let mut ok: i32 = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &mut ok);
    if ok == 0 {
        let log = shader_log(shader);
        glDeleteShader(shader);
        return Err(format!("着色器编译失败：{log}"));
    }
    Ok(shader)
}

unsafe fn shader_log(shader: GLuint) -> String {
    let mut buf = [0u8; 512];
    let mut len: i32 = 0;
    glGetShaderInfoLog(shader, buf.len() as i32, &mut len, buf.as_mut_ptr() as *mut c_char);
    let len = (len.max(0) as usize).min(buf.len());
    String::from_utf8_lossy(&buf[..len]).trim().to_string()
}

unsafe fn program_log(program: GLuint) -> String {
    let mut buf = [0u8; 512];
    let mut len: i32 = 0;
    glGetProgramInfoLog(program, buf.len() as i32, &mut len, buf.as_mut_ptr() as *mut c_char);
    let len = (len.max(0) as usize).min(buf.len());
    String::from_utf8_lossy(&buf[..len]).trim().to_string()
}
