package io.github.samolego.canta.ui.component

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * 播 mp4、并且把**黑色当透明**的播放视图：`MediaPlayer` 真解码（声音照常出），每一帧在 GPU 上
 * 过一道滤镜——纯黑算全透明，亮的地方保留。
 *
 * 为什么必须走 GL：mp4 没有 alpha 通道，`VideoView` / `SurfaceView` 只会把视频原样贴上去，
 * 黑就是黑（用户看到的那层黑框）。手机上也没有"带 alpha 的 mp4"这种现成解码。所以透明只能在
 * **画的那一步**做：
 *
 *  - `setEGLConfigChooser(8,8,8,8,...)` + `PixelFormat.TRANSLUCENT`：Surface 带 alpha；
 *  - `setZOrderOnTop(true)`：浮在所有 View 之上，透明处露出底下的聊天页；
 *  - 片元里 `alpha = (r+g+b) × 1.15`：黑底消失，只剩光效；
 *  - 加色混合 `SRC_ALPHA, ONE`：黑（src=0）一个像素都不加，比 alpha 覆盖更干净。
 */
/** 素材的像素尺寸（转码时统一成 720×1280，也就是 9:16）。 */
private object StickerFxVideo {
    const val WIDTH = 720f
    const val HEIGHT = 1280f
}

internal class AlphaVideoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {

    /** 播完 / 出错都回调一次。 */
    var onFinished: (() -> Unit)? = null

    private val renderer = VideoFrameRenderer()
    private var player: MediaPlayer? = null

    /** GL 纹理还没建好时先存着路径（`onSurfaceCreated` 之前 surfaceTexture 不可用）。 */
    private var pendingPath: String? = null

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        setZOrderOnTop(true)
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        renderer.onFrame = { requestRender() }
        renderer.onReady = { post { startIfReady() } }
        renderer.onFailed = { post { onFinished?.invoke() } }
    }

    fun play(path: String) {
        pendingPath = path
        startIfReady()
    }

    private fun startIfReady() {
        val path = pendingPath ?: return
        if (!renderer.ready) return
        pendingPath = null
        release()
        val media = MediaPlayer()
        player = media
        runCatching {
            media.setDataSource(path)
            media.setSurface(Surface(renderer.surfaceTexture))
            media.isLooping = false
            // 声音是素材自带的，不去动它：Volume 保持 1。
            media.setVolume(1f, 1f)
            media.setOnPreparedListener { it.start() }
            media.setOnCompletionListener { onFinished?.invoke() }
            media.setOnErrorListener { _, _, _ ->
                onFinished?.invoke()
                true
            }
            media.prepareAsync()
        }.onFailure { onFinished?.invoke() }
        requestRender()
    }

    fun release() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }
}

private class VideoFrameRenderer : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    lateinit var surfaceTexture: SurfaceTexture
        private set

    var ready = false
        private set

    var onFrame: (() -> Unit)? = null
    var onReady: (() -> Unit)? = null
    var onFailed: (() -> Unit)? = null

    private var textureId = 0
    private var program = 0
    private var aPosition = 0
    private var aTexCoord = 0
    private var uTexMatrix = 0
    private var uTexture = 0

    /** 素材已经裁成右半、9:16，所以纹理坐标取全幅。 */
    private val vertices: FloatBuffer = floatBufferOf(
        -1f, -1f,
        1f, -1f,
        -1f, 1f,
        1f, 1f,
    )

    private val texCoords: FloatBuffer = floatBufferOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f,
    )

    private val texMatrix = FloatArray(16)

    /** 视图实际多大（`onSurfaceChanged` 给的）；用来把视频按自己的比例居中摆进去。 */
    private var viewWidth = 0
    private var viewHeight = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        runCatching {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            textureId = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            for (param in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, param, GLES20.GL_LINEAR)
            }
            for (param in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, param, GLES20.GL_CLAMP_TO_EDGE)
            }

            surfaceTexture = SurfaceTexture(textureId).apply {
                setOnFrameAvailableListener(this@VideoFrameRenderer)
            }

            program = buildProgram()
            aPosition = GLES20.glGetAttribLocation(program, "aPosition")
            aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
            uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
            uTexture = GLES20.glGetUniformLocation(program, "uTexture")

            GLES20.glClearColor(0f, 0f, 0f, 0f)
            ready = true
            onReady?.invoke()
        }.onFailure { onFailed?.invoke() }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
        applyViewport()
    }

    /**
     * 把视频按**自己的**宽高比摆进视口，居中。
     *
     * 不这么做的话：视图铺满消息区（宽 = 屏宽、高 = 消息区高），而纹理坐标是 0~1 铺满整个
     * 视口，9:16 的画面就被拉成"屏宽 × 消息区高"——用户看到的横向拉伸。这里按
     * `min(视口宽/视频宽, 视口高/视频高)` 等比缩放，两边留出来的地方是透明的，
     * 所以宽度仍然是屏幕宽度，只是不会再变形。
     */
    /**
     * 视口铺满整个画面，纹理按 **center-crop** 取——视频填满屏幕又不失真。
     *
     * 用户要的是"整屏显示原视频"：视口就是全屏，把素材按自己的比例放大到刚好盖住，
     * 多出来的那一条边裁掉。所以既不会留黑边，也不会横向拉伸。
     */
    private fun applyViewport() {
        if (viewWidth <= 0 || viewHeight <= 0) return
        GLES20.glViewport(0, 0, viewWidth, viewHeight)

        val viewAspect = viewWidth.toFloat() / viewHeight
        val videoAspect = StickerFxVideo.WIDTH / StickerFxVideo.HEIGHT
        var u0 = 0f
        var v0 = 0f
        var u1 = 1f
        var v1 = 1f
        if (viewAspect < videoAspect) {
            // 屏幕比素材更"竖"：裁掉左右。
            val k = viewAspect / videoAspect
            u0 = (1f - k) / 2f
            u1 = 1f - u0
        } else {
            // 屏幕比素材更"横"：裁掉上下。
            val k = videoAspect / viewAspect
            v0 = (1f - k) / 2f
            v1 = 1f - v0
        }
        texCoords.put(0, u0).put(1, v0)
        texCoords.put(2, u1).put(3, v0)
        texCoords.put(4, u0).put(5, v1)
        texCoords.put(6, u1).put(7, v1)
        texCoords.position(0)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (!ready) return
        // 每次重设：`glClear` 之后视口还留着上一帧的值，重建时可能不对。
        applyViewport()
        runCatching { surfaceTexture.updateTexImage() }
        surfaceTexture.getTransformMatrix(texMatrix)

        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(uTexture, 0)
        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)

        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, vertices)
        GLES20.glEnableVertexAttribArray(aTexCoord)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 0, texCoords)

        // 加色：颜色已经在片元里预乘过 alpha，所以这里用 ONE/ONE——黑（0）一个像素都不加，
        // 亮的地方把光叠在底下的聊天页上。
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPosition)
        GLES20.glDisableVertexAttribArray(aTexCoord)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        onFrame?.invoke()
    }

    private fun buildProgram(): Int {
        val vs = compile(
            GLES20.GL_VERTEX_SHADER,
            """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
            """.trimIndent(),
        )
        val fs = compile(
            GLES20.GL_FRAGMENT_SHADER,
            """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            void main() {
                vec4 c = texture2D(uTexture, vTexCoord);
                // 暗部整段丢掉：原来 `(r+g+b) * 1.15` 让 20/255 的暗部也带着 0.27 的 alpha，
                // 加色混合之后就是用户说的"表面被遮住一层"的灰雾。这里先减掉一个基底，
                // 再做斜率放大——纯黑和接近黑的背景彻底透明，只有真正的光留下来。
                float lum = (c.r + c.g + c.b) / 3.0;
                float a = clamp((lum - 0.055) * 3.0, 0.0, 1.0);
                gl_FragColor = vec4(c.rgb * a, a);
            }
            """.trimIndent(),
        )
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }

    private fun floatBufferOf(vararg values: Float): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(values)
                position(0)
            }
}
