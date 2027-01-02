package io.github.samolego.canta.core

import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.webadb.await
import kotlin.io.encoding.Base64
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.Promise
import kotlin.js.js

/**
 * Web (WASM) [CantaPlatform], using browser APIs directly.
 */
class WebCantaPlatform : AdbCantaPlatform(TAG) {

    private companion object {
        const val TAG = "WebCantaPlatform"
    }

    override fun openUrl(url: String) {
        try {
            jsWindowOpen(url)
        } catch (e: Exception) {
            LogUtils.e(TAG, "Failed to open URL '$url'", e)
        }
    }

    override fun copyToClipboard(text: String) {
        try {
            jsCopyText(text)
        } catch (e: Exception) {
            LogUtils.e(TAG, "Failed to copy to clipboard", e)
        }
    }

    override fun readClipboard(): String? = null

    @OptIn(ExperimentalWasmJsInterop::class)
    override suspend fun pickFeedbackImages(remaining: Int): List<ByteArray> {
        val images = jsPickFeedbackImages(remaining, ImageBed.MAX_BYTES).await()
        return List(images.length) { index ->
            jsFeedbackImageAt(images, index)?.let { Base64.decode(it) } ?: ByteArray(0)
        }
    }
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsWindowOpen(url: String) {
    js("window.open(url, '_blank', 'noopener')")
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsCopyText(text: String) {
    // writeText returns a Promise; report rejections instead of dropping them.
    js("navigator.clipboard.writeText(text).catch(e => console.error('Clipboard write failed', e))")
}

@OptIn(ExperimentalWasmJsInterop::class)
private external interface JsFeedbackImages : JsAny {
    val length: Int
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsFeedbackImageAt(images: JsFeedbackImages, index: Int): String? = js("images[index]")

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsPickFeedbackImages(remaining: Int, maxBytes: Int): Promise<JsFeedbackImages> = js(
    """new Promise(resolve => {
        const input = document.createElement('input');
        input.type = 'file';
        input.accept = 'image/jpeg,image/png,image/gif,image/webp';
        input.multiple = true;
        input.hidden = true;
        input.addEventListener('cancel', () => {
            input.remove();
            resolve([]);
        }, { once: true });
        input.addEventListener('change', async () => {
            const files = Array.from(input.files);
            input.remove();
            const images = [];
            for (const file of files.slice(0, remaining)) {
                if (!file.size || file.size > maxBytes) {
                    images.push(null);
                } else {
                    images.push(await new Promise(read => {
                        const reader = new FileReader();
                        reader.onload = () => read(String(reader.result).split(',', 2)[1]);
                        reader.onerror = reader.onabort = () => read(null);
                        reader.readAsDataURL(file);
                    }).catch(() => null));
                }
            }
            if (files.length > remaining) images.push(null);
            resolve(images);
        }, { once: true });
        document.body.appendChild(input);
        input.click();
    })""",
)
