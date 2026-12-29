package com.captionai.app.engine.whisper

import android.util.Log
import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong

/**
 * Callback interface invoked from native whisper.cpp decoding progress.
 */
interface ProgressListener {
    fun onProgress(percent: Int)
}

/**
 * Raw token output returned by native whisper.cpp.
 * Text is transported as UTF-8 bytes to avoid JNI Modified UTF-8 issues with Devanagari
 * or partial multi-byte subword tokens.
 */
class NativeToken(
    val startMs: Long,
    val endMs: Long,
    val textUtf8: ByteArray,
    val probability: Float
)

/**
 * Raw segment output returned by native whisper.cpp.
 */
class NativeSegment(
    val startMs: Long,
    val endMs: Long,
    val textUtf8: ByteArray,
    val tokens: Array<NativeToken>
)

/**
 * Raw transcription result returned by native whisper.cpp.
 */
class NativeTranscriptionResult(
    val statusCode: Int,
    val detectedLanguage: String,
    val aborted: Boolean,
    val segments: Array<NativeSegment>
)

/**
 * Safe Kotlin wrapper around the whisper.cpp JNI native library.
 * Always call [close] (or use `.use {}`) to free native model memory promptly.
 */
class WhisperBridge : Closeable {

    private val handlePtr = AtomicLong(0L)

    val isLoaded: Boolean
        get() = handlePtr.get() != 0L

    fun loadModel(modelPath: String): Boolean {
        ensureLibraryLoaded()
        close()
        val ptr = nativeInitContext(modelPath)
        handlePtr.set(ptr)
        return ptr != 0L
    }

    fun isMultilingual(): Boolean {
        val ptr = handlePtr.get()
        if (ptr == 0L) return false
        return nativeIsMultilingual(ptr)
    }

    fun requestAbort() {
        val ptr = handlePtr.get()
        if (ptr != 0L) {
            nativeRequestAbort(ptr)
        }
    }

    fun transcribe(
        audioSamples: FloatArray,
        threads: Int,
        languageCode: String,
        initialPrompt: String?,
        detectLanguageOnly: Boolean = false,
        musicMode: Boolean = false,
        progressListener: ProgressListener? = null
    ): NativeTranscriptionResult? {
        val ptr = handlePtr.get()
        if (ptr == 0L) return null
        return nativeTranscribe(
            handlePtr = ptr,
            audioSamples = audioSamples,
            nThreads = threads.coerceIn(1, 8),
            languageCode = languageCode,
            initialPrompt = initialPrompt ?: "",
            detectLanguageOnly = detectLanguageOnly,
            musicMode = musicMode,
            progressListener = progressListener
        )
    }

    fun getSystemInfo(): String {
        ensureLibraryLoaded()
        return nativeSystemInfo()
    }

    fun getVersion(): String {
        ensureLibraryLoaded()
        return nativeVersion()
    }

    override fun close() {
        val ptr = handlePtr.getAndSet(0L)
        if (ptr != 0L) {
            nativeFreeContext(ptr)
        }
    }

    private external fun nativeSystemInfo(): String
    private external fun nativeVersion(): String
    private external fun nativeInitContext(modelPath: String): Long
    private external fun nativeIsMultilingual(handlePtr: Long): Boolean
    private external fun nativeRequestAbort(handlePtr: Long)
    private external fun nativeFreeContext(handlePtr: Long)
    private external fun nativeTranscribe(
        handlePtr: Long,
        audioSamples: FloatArray,
        nThreads: Int,
        languageCode: String,
        initialPrompt: String,
        detectLanguageOnly: Boolean,
        musicMode: Boolean,
        progressListener: ProgressListener?
    ): NativeTranscriptionResult?

    companion object {
        private const val TAG = "WhisperBridge"
        @Volatile
        private var libraryLoaded = false
        @Volatile
        private var loadError: Throwable? = null

        fun isNativeLibraryAvailable(): Boolean {
            return try {
                ensureLibraryLoaded()
                true
            } catch (t: Throwable) {
                Log.e(TAG, "Native whisper library unavailable", t)
                false
            }
        }

        fun lastLoadError(): Throwable? = loadError

        @Synchronized
        fun ensureLibraryLoaded() {
            if (libraryLoaded) return
            try {
                System.loadLibrary("captionai_whisper")
                libraryLoaded = true
                loadError = null
                Log.i(TAG, "Loaded libcaptionai_whisper.so successfully")
            } catch (t: Throwable) {
                loadError = t
                throw t
            }
        }
    }
}
