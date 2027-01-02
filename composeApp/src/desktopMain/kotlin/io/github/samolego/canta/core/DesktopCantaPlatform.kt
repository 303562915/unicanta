package io.github.samolego.canta.core

import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.security.MessageDigest

/** Desktop [CantaPlatform], using AWT for the browser and clipboard. */
class DesktopCantaPlatform : AdbCantaPlatform(TAG) {

    private companion object {
        const val TAG = "DesktopCantaPlatform"
    }

    override fun openUrl(url: String) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(java.net.URI(url))
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "Failed to open URL '$url'", e)
        }
    }

    override fun copyToClipboard(text: String) {
        try {
            Toolkit.getDefaultToolkit()
                .systemClipboard
                .setContents(StringSelection(text), null)
        } catch (e: Exception) {
            LogUtils.e(TAG, "Failed to copy to clipboard", e)
        }
    }

    override fun readClipboard(): String? {
        return try {
            Toolkit.getDefaultToolkit()
                .systemClipboard
                .getData(DataFlavor.stringFlavor) as? String
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun pickFeedbackImages(remaining: Int): List<ByteArray> = withContext(Dispatchers.IO) {
        val dialog = FileDialog(null as Frame?, "Select feedback images", FileDialog.LOAD)
        val files = try {
            dialog.isMultipleMode = true
            dialog.isVisible = true
            dialog.files
        } finally {
            dialog.dispose()
        }
        files.take(remaining + 1).mapIndexed { index, file ->
            if (index == remaining || !file.isFile || file.length() !in 1..ImageBed.MAX_BYTES.toLong()) {
                ByteArray(0)
            } else {
                runCatching { file.readBytes() }.getOrElse { ByteArray(0) }
            }
        }
    }

    /** The user's Downloads folder, or the home directory when there is none. */
    override fun exportLog(fileName: String, content: String): String? = try {
        val home = File(System.getProperty("user.home"))
        val downloads = File(home, "Downloads").let { if (it.isDirectory) it else home }
        val file = File(downloads, fileName)
        file.writeText(content)
        file.absolutePath
    } catch (e: Exception) {
        LogUtils.e(TAG, "Could not write '$fileName' to the Downloads folder", e)
        null
    }

    /**
     * 桌面版的"保存到相册"：写进用户的 Downloads 文件夹，重名就加 `(1)`、`(2)`。
     *
     * 没有 Files 对话框是有意的——看图界面上点一下就该落地，再弹一次"选保存到哪"是多余的一步；
     * 用户要换位置，从 Downloads 里再拖走就行。
     */
    override suspend fun saveChatImage(fileName: String, bytes: ByteArray): Boolean =
        withContext(Dispatchers.IO) {
            try {
                if (bytes.isEmpty()) return@withContext false
                val home = File(System.getProperty("user.home"))
                val downloads = File(home, "Downloads").let { if (it.isDirectory) it else home }
                val wanted = fileName.trim().ifBlank { "chat-image.jpg" }
                val stem = wanted.substringBeforeLast('.', wanted)
                val ext = wanted.substringAfterLast('.', "").let { if (it.isBlank()) "jpg" else it }
                var target = File(downloads, "$stem.$ext")
                var index = 1
                while (target.exists()) {
                    target = File(downloads, "$stem($index).$ext")
                    index++
                    if (index > 999) return@withContext false
                }
                target.writeBytes(bytes)
                true
            } catch (e: Exception) {
                LogUtils.e(TAG, "Could not save '$fileName' to the Downloads folder", e)
                false
            }
        }

    /**
     * 用 AWT 的文件对话框挑一个文本文件，读成字符串。
     *
     * 对话框必须在事件分发线程上开；关窗口（取消）就回答 null。
     */
    override suspend fun pickTextFile(mimeTypes: List<String>): String? = withContext(Dispatchers.IO) {
        try {
            val dialog = FileDialog(null as Frame?, "选择名单文件", FileDialog.LOAD)
            dialog.isVisible = true
            val directory = dialog.directory ?: return@withContext null
            val file = dialog.file ?: return@withContext null
            File(directory, file).takeIf { it.isFile }?.readText()
        } catch (e: Exception) {
            LogUtils.e(TAG, "Could not pick a text file", e)
            null
        }
    }

    /**
     * 用 AWT 的保存对话框让用户挑位置，再把内容写进去；取消回答 null。
     */
    override suspend fun saveFileAs(fileName: String, content: String, mimeType: String): String? =
        withContext(Dispatchers.IO) {
            try {
                val dialog = FileDialog(null as Frame?, "保存名单", FileDialog.SAVE)
                dialog.file = fileName
                dialog.isVisible = true
                val directory = dialog.directory ?: return@withContext null
                val name = dialog.file ?: return@withContext null
                val file = File(directory, name)
                file.writeText(content)
                file.absolutePath
            } catch (e: Exception) {
                LogUtils.e(TAG, "Could not save '$fileName'", e)
                null
            }
        }

    /**
     * The desktop has no equivalent of `ANDROID_ID`: an identity scoped to this machine and user
     * is the best available. Unlike Android this does survive a reinstall, which is what the
     * lookup key is for.
     */
    override fun deviceKey(): String {
        val raw = listOf(
            System.getProperty("os.name").orEmpty(),
            System.getProperty("os.arch").orEmpty(),
            System.getProperty("user.name").orEmpty(),
            System.getProperty("user.home").orEmpty(),
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.joinToString("") { byte -> ((byte.toInt() and 0xFF) or 0x100).toString(16).substring(1) }
    }
}
