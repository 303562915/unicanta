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
 * 一个播 mp4、并且**把黑色当透明**的播放视图：`MediaPlayer` 真在解码，只是每一帧在 GPU 上过一道
 * 滤镜——纯黑（`r=g=b=0`）算全透明，亮的地方保留。
 *
 * 为什么要自己拿 GL 画：这 18 段素材是**黑底光效**，而 `VideoView` / `SurfaceView` 只会把视频
 * 原样贴上去，黑就是黑——那就是用户看到的"黑窗口"。手机上也没有"带 alpha 的视频"这种现成解码
 * （VP9-alpha / HEVC-alpha 各家支持参差），所以透明只能在**画的那一步**做：
 *
 *  - `setEGLConfigChooser(8,8,8,8,...)` + `PixelFormat.TRANSLUCENT`：让这个 Surface 带 alpha；
 *  - `setZOrderOnTop(true)`：把它提到所有 View 之上，透明的地方露出底下的聊天页；
 *  - 片元着色器里 `alpha = (r+g+b) × 1.15`：黑底自然消失，光效按自己有多亮浮现。
 *
 * 位置和大小由 Compose 那边的布局决定（`AndroidView` 的 modifier），所以它只是"浮在消息区上层
 * 的一块"，不是整页盖住。
 */
internal class AlphaVideoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {

    /** 播完 / 出错都回调一次；由 Compose 那一侧收掉自己。 */
    var onFinished: (() -> Unit)? = null

    private val renderer = VideoFrameRenderer()
    private var player: MediaPlayer? = null

    /**
     * 想播的那一段；GL 上下文还没建好（`surfaceTexture` 是 `lateinit`）时先存在这儿。
     *
     * 早先的写法是 `factory` 里直接 `play()`，而那时 `onSurfaceCreated` 往往还没跑，
     * 读 `renderer.surfaceTexture` 抛 `UninitializedPropertyAccessException`，被 runCatching
     * 吞掉 → 立刻 `onFinished` → **什么都不播**。所以播放必须等 GL 那边就绪。
     */
    private var pendingPath: String? = null

    init {
        setEGLContextClientVersion(2)
        // 8/8/8/8：要 alpha 通道，否则透明没有地方落。
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        setZOrderOnTop(true)
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        renderer.onFrame = { requestRender() }
        renderer.onReady = {
            // GL 线程 → 主线程：MediaPlayer 在主线程建、主线程放，删除也在这一侧。
            post { startIfReady() }
        }
        renderer.onFailed = { onFinished?.invoke() }
    }

    /** 换一段视频。同一个 View 复用，不重建 GL 上下文。 */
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
            media.setOnPreparedListener { it.start() }
            media.setOnCompletionListener { onFinished?.invoke() }
            media.setOnErrorListener { _, _, _ ->
                onFinished?.invoke()
                true
            }
            media.prepareAsync()
        }.onFailure {
            onFinished?.invoke()
        }
        requestRender()
    }

    fun release() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }
}

/**
 * 画一帧视频：外部纹理 → 一个铺满的矩形，片元里把亮度写进 alpha。
 *
 * `RENDERMODE_WHEN_DIRTY` + `onFrameAvailable` 里 `requestRender()`：来一帧画一帧，不空转。
 */
private class VideoFrameRenderer : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    /** `MediaPlayer` 要往这张外部纹理上贴帧；只有 [ready] 为真时才可用。 */
    lateinit var surfaceTexture: SurfaceTexture
        private set

    /** GL 上下文与纹理都建好了：`surfaceTexture` 现在能用了。 */
    var ready = false
        private set

    /** 来新帧了：让外面重画一帧。 */
    var onFrame: (() -> Unit)? = null

    /** 就绪了（在 **GL 线程**回调）：外面要切到主线程再建播放器。 */
    var onReady: (() -> Unit)? = null

    /** 画面起不来（着色器编译失败之类）：让它收掉自己。 */
    var onFailed: (() -> Unit)? = null

    private var textureId = 0
    private var program = 0
    private var aPosition = 0
    private var aTexCoord = 0
    private var uTexMatrix = 0
    private var uTexture = 0

    /** 一个铺满整块的全屏方块：两个三角形。 */
    private val vertices: FloatBuffer = floatBufferOf(
        -1f, -1f,
        1f, -1f,
        -1f, 1f,
        1f, 1f,
    )

    /**
     * 只取素材的**右半**（u 从 0.5 到 1）。
     *
     * 这 18 段原片的左半边是**灰色参考区**（导出模板带的占位，不是内容），右半边才是光效本身。
     * 全幅播出来左边那块灰就一直挂在画面上；只采右半，再把视图做成 1:2 的竖条，就是用户要的
     * 「只要右边一半」。
     */
    private val texCoords: FloatBuffer = floatBufferOf(
        0.5f, 0f,
        1f, 0f,
        0.5f, 1f,
        1f, 1f,
    )

    private val texMatrix = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        runCatching {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            textureId = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            for (param in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
                GLES20.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    param,
                    GLES20.GL_LINEAR,
                )
            }
            for (param in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
                GLES20.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    param,
                    GLES20.GL_CLAMP_TO_EDGE,
                )
            }

            surfaceTexture = SurfaceTexture(textureId).apply {
                setOnFrameAvailableListener(this@VideoFrameRenderer)
            }

            program = buildProgram()
            aPosition = GLES20.glGetAttribLocation(program, "aPosition")
            aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
            uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
            uTexture = GLES20.glGetUniformLocation(program, "uTexture")

            // 透明底：清成 0，否则上一帧的残留会糊在光效后面。
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            ready = true
            onReady?.invoke()
        }.onFailure {
            onFailed?.invoke()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (!ready) return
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

        // **加色**混合：`src × alpha + dst`。黑色（src = 0、alpha = 0）什么都不加，等于完全
        // 透明；亮的地方把光叠在底下的聊天页上。这比 alpha 覆盖更彻底——不会再有一圈黑框。
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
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
                float a = clamp((c.r + c.g + c.b) * 1.15, 0.0, 1.0);
                gl_FragColor = vec4(c.rgb, a);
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
