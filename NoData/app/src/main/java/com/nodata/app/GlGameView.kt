package com.nodata.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.view.MotionEvent
import com.eclipsesource.v8.JavaCallback
import com.eclipsesource.v8.JavaVoidCallback
import com.eclipsesource.v8.V8
import com.eclipsesource.v8.V8Array
import com.eclipsesource.v8.V8Object
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * Native game engine: an embedded V8 runs the game package (main.js) on the GL thread and an
 * OpenGL ES 2 batch renderer draws what the game queues through NoData.gfx.
 * The nodata bridge is the same object the WebView runtime uses (GameActivity.Bridge).
 */
class GlGameView(
    private val act: GameActivity,
    private val bridge: GameActivity.Bridge,
    private val info: GameInfo
) : GLSurfaceView(act), GLSurfaceView.Renderer {

    private var v8: V8? = null
    private val events = ConcurrentLinkedQueue<String>()
    private var w = 1
    private var h = 1
    private var last = 0L
    private var fps = 60.0
    private var failed = false

    private class Tex(val id: Int, val w: Int, val h: Int)
    private val textures = HashMap<Int, Tex>()
    private var nextTex = 1
    private var white = 0
    private var program = 0
    private var aPos = 0; private var aUv = 0; private var aCol = 0; private var uView = 0; private var uTex = 0
    private var cmds = DoubleArray(0)
    private var cmdCount = 0
    private var clearR = 0f; private var clearG = 0f; private var clearB = 0f
    private val maxBatch = 2000
    private val verts: FloatBuffer = ByteBuffer.allocateDirect(maxBatch * 6 * 8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(this)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun emit(js: String) { events.add(js) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> "down"
            MotionEvent.ACTION_MOVE -> "move"
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> "up"
            else -> return true
        }
        events.add("NoData._touch('$t',${e.x},${e.y})")
        return true
    }

    fun shutdown() {
        queueEvent {
            try { v8?.release(true) } catch (e: Throwable) {}
            v8 = null
        }
    }

    // ---------------- GL ----------------

    private fun shader(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type); GLES20.glShaderSource(s, src); GLES20.glCompileShader(s); return s
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val vs = "attribute vec2 aPos; attribute vec2 aUv; attribute vec4 aCol; uniform vec2 uView; varying vec2 vUv; varying vec4 vCol;" +
            "void main(){ vUv=aUv; vCol=aCol; gl_Position=vec4(aPos.x/uView.x*2.0-1.0, 1.0-aPos.y/uView.y*2.0, 0.0, 1.0); }"
        val fs = "precision mediump float; varying vec2 vUv; varying vec4 vCol; uniform sampler2D uTex;" +
            "void main(){ gl_FragColor = texture2D(uTex, vUv) * vec4(vCol.rgb*vCol.a, vCol.a); }"
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(program)
        aPos = GLES20.glGetAttribLocation(program, "aPos"); aUv = GLES20.glGetAttribLocation(program, "aUv")
        aCol = GLES20.glGetAttribLocation(program, "aCol")
        uView = GLES20.glGetUniformLocation(program, "uView"); uTex = GLES20.glGetUniformLocation(program, "uTex")
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); bmp.eraseColor(-1)
        white = upload(bmp).id
        if (v8 == null && !failed) startEngine()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        w = width; h = height
        GLES20.glViewport(0, 0, width, height)
    }

    private fun upload(bmp: Bitmap): Tex {
        val ids = IntArray(1); GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        val t = Tex(ids[0], bmp.width, bmp.height)
        bmp.recycle()
        return t
    }

    private fun register(t: Tex): Int { val k = nextTex++; textures[k] = t; return k }

    // ---------------- V8 ----------------

    private fun fail(msg: String) {
        failed = true
        android.util.Log.e("NoData", "engine: $msg")
        act.runOnUiThread { android.widget.Toast.makeText(act, msg, android.widget.Toast.LENGTH_LONG).show() }
    }

    private fun startEngine() {
        try {
            val rt = V8.createV8Runtime()
            v8 = rt
            val nd = V8Object(rt)
            rt.add("__nd", nd)
            nd.registerJavaMethod(JavaCallback { _, _ -> bridge.getSession() }, "getSession")
            nd.registerJavaMethod(JavaCallback { _, p -> bridge.translate(p.getString(0)) }, "translate")
            nd.registerJavaMethod(JavaCallback { _, p -> bridge.loadFileAsString(p.getString(0)) }, "loadFileAsString")
            nd.registerJavaMethod(JavaVoidCallback { _, p -> bridge.sendMove(p.getString(0)) }, "sendMove")
            nd.registerJavaMethod(JavaVoidCallback { _, p -> bridge.socketSend(p.getString(0)) }, "socketSend")
            nd.registerJavaMethod(JavaVoidCallback { _, p -> bridge.finish(p.getString(0)) }, "finish")
            nd.registerJavaMethod(JavaVoidCallback { _, p -> bridge.log(p.getString(0)) }, "log")
            nd.registerJavaMethod(JavaVoidCallback { _, _ -> bridge.exit() }, "exit")
            nd.registerJavaMethod(JavaVoidCallback { _, p ->
                clearR = p.getDouble(0).toFloat(); clearG = p.getDouble(1).toFloat(); clearB = p.getDouble(2).toFloat()
            }, "clear")
            nd.registerJavaMethod(JavaCallback { _, p ->
                val data = GameStore.read(info, p.getString(0))
                val bmp = data?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                if (bmp == null) -1 else register(upload(bmp))
            }, "loadTexture")
            nd.registerJavaMethod(JavaCallback { _, p ->
                val str = p.getString(0); val size = p.getDouble(1).toFloat(); val color = p.getInteger(2)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color }
                val fm = paint.fontMetrics
                val bw = maxOf(1, Math.ceil(paint.measureText(str).toDouble()).toInt() + 4)
                val bh = maxOf(1, Math.ceil((fm.descent - fm.ascent).toDouble()).toInt() + 4)
                val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawText(str, 2f, 2f - fm.ascent, paint)
                register(upload(bmp))
            }, "textTexture")
            nd.registerJavaMethod(JavaCallback { _, p -> textures[p.getInteger(0)]?.let { "${it.w},${it.h}" } ?: "0,0" }, "textureSize")
            nd.registerJavaMethod(JavaVoidCallback { _, p ->
                textures.remove(p.getInteger(0))?.let { GLES20.glDeleteTextures(1, intArrayOf(it.id), 0) }
            }, "freeTexture")
            nd.registerJavaMethod(JavaVoidCallback { _, p ->
                val arr = p.getObject(0) as V8Array
                val n = arr.length()
                val d = arr.getDoubles(0, n)
                arr.release()
                cmds = d; cmdCount = n / 10
            }, "draw")
            nd.release()

            val prelude = act.assets.open("runtime/engine.js").bufferedReader().use { it.readText() }
            rt.executeVoidScript(prelude, "engine.js", 0)
            val src = GameStore.read(info, info.entry)?.toString(Charsets.UTF_8) ?: throw IllegalStateException("missing ${info.entry}")
            rt.executeVoidScript(src, info.entry, 0)
            rt.executeVoidScript("window.Game.start(NoData.session)", "start", 0)
            last = System.nanoTime()
        } catch (t: Throwable) {
            fail("Engine error: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        val rt = v8
        if (rt != null && !failed) {
            try {
                while (true) { val js = events.poll() ?: break; rt.executeVoidScript(js, "event", 0) }
                val now = System.nanoTime()
                val dt = ((now - last) / 1e9).coerceIn(0.0, 0.25); last = now
                if (dt > 0) fps = fps * 0.9 + (1.0 / dt) * 0.1
                cmdCount = 0
                rt.executeVoidScript("NoData._frame($dt,$w,$h,$fps)", "frame", 0)
            } catch (t: Throwable) { fail("Game error: ${t.message ?: t.javaClass.simpleName}") }
        }
        GLES20.glClearColor(clearR, clearG, clearB, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (cmdCount > 0) drawCommands()
    }

    private fun drawCommands() {
        GLES20.glUseProgram(program)
        GLES20.glUniform2f(uView, w.toFloat(), h.toFloat())
        GLES20.glUniform1i(uTex, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        var i = 0
        var curTex = Int.MIN_VALUE
        var inBatch = 0
        verts.clear()
        fun flush() {
            if (inBatch == 0) return
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (curTex < 0) white else (textures[curTex]?.id ?: white))
            verts.position(0); GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 32, verts)
            verts.position(2); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 32, verts)
            verts.position(4); GLES20.glVertexAttribPointer(aCol, 4, GLES20.GL_FLOAT, false, 32, verts)
            GLES20.glEnableVertexAttribArray(aPos); GLES20.glEnableVertexAttribArray(aUv); GLES20.glEnableVertexAttribArray(aCol)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, inBatch * 6)
            inBatch = 0; verts.clear()
        }
        val c = cmds
        while (i < cmdCount) {
            val o = i * 10
            val tex = c[o].toInt()
            if (tex != curTex || inBatch >= maxBatch) { flush(); curTex = tex }
            val x = c[o + 1].toFloat(); val y = c[o + 2].toFloat(); val sw = c[o + 3].toFloat(); val sh = c[o + 4].toFloat()
            val rot = c[o + 5]
            val cr = c[o + 6].toFloat(); val cg = c[o + 7].toFloat(); val cb = c[o + 8].toFloat(); val ca = c[o + 9].toFloat()
            val cx = x + sw / 2; val cy = y + sh / 2
            val hx = sw / 2; val hy = sh / 2
            val cs = cos(rot).toFloat(); val sn = sin(rot).toFloat()
            // corners: TL, TR, BR, BL
            fun v(lx: Float, ly: Float, u: Float, vv: Float) {
                verts.put(cx + lx * cs - ly * sn); verts.put(cy + lx * sn + ly * cs)
                verts.put(u); verts.put(vv)
                verts.put(cr); verts.put(cg); verts.put(cb); verts.put(ca)
            }
            v(-hx, -hy, 0f, 0f); v(hx, -hy, 1f, 0f); v(hx, hy, 1f, 1f)
            v(-hx, -hy, 0f, 0f); v(hx, hy, 1f, 1f); v(-hx, hy, 0f, 1f)
            inBatch++; i++
        }
        flush()
    }
}
