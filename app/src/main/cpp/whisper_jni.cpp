#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "whisper.h"

#define LOG_TAG "CaptionAI-WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct WhisperHandle {
    whisper_context * ctx = nullptr;
    std::mutex mutex;
    std::atomic<bool> abort_requested{false};
};

struct ProgressContext {
    JNIEnv * env = nullptr;
    jobject listener = nullptr;
    jmethodID on_progress = nullptr;
    WhisperHandle * handle = nullptr;
};

static jbyteArray toByteArray(JNIEnv * env, const char * str) {
    if (!str) {
        jbyteArray empty = env->NewByteArray(0);
        return empty;
    }
    const size_t len = std::strlen(str);
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (arr && len > 0) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len),
                                reinterpret_cast<const jbyte *>(str));
    }
    return arr;
}

static jbyteArray toByteArray(JNIEnv * env, const std::string & str) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(str.size()));
    if (arr && !str.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(str.size()),
                                reinterpret_cast<const jbyte *>(str.data()));
    }
    return arr;
}

static bool whisperAbortCallback(void * user_data) {
    auto * handle = static_cast<WhisperHandle *>(user_data);
    return handle && handle->abort_requested.load(std::memory_order_acquire);
}

static void whisperProgressCallback(
        struct whisper_context * /*ctx*/,
        struct whisper_state * /*state*/,
        int progress,
        void * user_data) {
    auto * pctx = static_cast<ProgressContext *>(user_data);
    if (!pctx || !pctx->env || !pctx->listener || !pctx->on_progress) {
        return;
    }
    if (pctx->handle && pctx->handle->abort_requested.load(std::memory_order_acquire)) {
        return;
    }
    pctx->env->CallVoidMethod(pctx->listener, pctx->on_progress, static_cast<jint>(progress));
    if (pctx->env->ExceptionCheck()) {
        pctx->env->ExceptionClear();
    }
}

static std::string jstringToStdString(JNIEnv * env, jstring jstr) {
    if (!jstr) return {};
    const char * chars = env->GetStringUTFChars(jstr, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

static std::string trimUtf8(const std::string & s) {
    size_t start = 0;
    while (start < s.size() && (s[start] == ' ' || s[start] == '\t' || s[start] == '\n' || s[start] == '\r')) {
        ++start;
    }
    size_t end = s.size();
    while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t' || s[end - 1] == '\n' || s[end - 1] == '\r')) {
        --end;
    }
    return s.substr(start, end - start);
}

static bool isSpecialWhisperToken(const char * text, whisper_token id, whisper_token eot) {
    if (id >= eot) return true;
    if (!text || text[0] == '\0') return true;
    const size_t len = std::strlen(text);
    // Special tokens look like "[_BEG_]", "[_TT_123]", "<|en|>"
    if (len >= 4 && text[0] == '[' && text[1] == '_' && text[len - 1] == ']') return true;
    if (len >= 4 && text[0] == '<' && text[1] == '|' && text[len - 2] == '|' && text[len - 1] == '>') return true;
    return false;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_captionai_app_engine_whisper_WhisperBridge_nativeSystemInfo(
        JNIEnv * env,
        jobject /*thiz*/) {
    const char * info = whisper_print_system_info();
    return env->NewStringUTF(info ? info : "whisper.cpp");
}

JNIEXPORT jstring JNICALL
Java_com_captionai_app_engine_whisper_WhisperBridge_nativeVersion(
        JNIEnv * env,
        jobject /*thiz*/) {
    return env->NewStringUTF(whisper_version());
}

JNIEXPORT jlong JNICALL
Java_com_captionai_app_engine_whisper_WhisperBridge_nativeInitContext(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring model_path) {
    const std::string path = jstringToStdString(env, model_path);
    if (path.empty()) {
        LOGE("nativeInitContext called with empty model path");
        return 0L;
    }

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = false;

    LOGI("Loading Whisper model from: %s", path.c_str());
    whisper_context * ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    if (!ctx) {
        LOGE("Failed to initialize whisper_context from %s", path.c_str());
        return 0L;
    }

    auto * handle = new WhisperHandle();
    handle->ctx = ctx;
    LOGI("Whisper context initialized (multilingual=%d)", whisper_is_multilingual(ctx) ? 1 : 0);
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT jboolean JNICALL
Java_com_captionai_app_engine_whisper_WhisperBridge_nativeIsMultilingual(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle_ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(handle_ptr);
    if (!handle) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(handle->mutex);
    return (handle->ctx && whisper_is_multilingual(handle->ctx)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_captionai_app_engine_whisper_WhisperBridge_nativeRequestAbort(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle_ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(handle_ptr);
    if (!handle) return;
    handle->abort_requested.store(true, std::memory_order_release);
    LOGI("Abort requested for whisper handle %p", handle);
}

JNIEXPORT void JNICALL
Java_com_captionai_app_engine_whisper_WhisperBridge_nativeFreeContext(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle_ptr) {
    auto * handle = reinterpret_cast<WhisperHandle *>(handle_ptr);
    if (!handle) return;
    handle->abort_requested.store(true, std::memory_order_release);
    {
        std::lock_guard<std::mutex> lock(handle->mutex);
        if (handle->ctx) {
            whisper_free(handle->ctx);
            handle->ctx = nullptr;
        }
    }
    delete handle;
    LOGI("Whisper context freed");
}

JNIEXPORT jobject JNICALL
Java_com_captionai_app_engine_whisper_WhisperBridge_nativeTranscribe(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong handle_ptr,
        jfloatArray audio_samples,
        jint n_threads,
        jstring language_code,
        jstring initial_prompt,
        jboolean detect_language_only,
        jboolean music_mode,
        jobject progress_listener) {

    auto * handle = reinterpret_cast<WhisperHandle *>(handle_ptr);
    if (!handle || !audio_samples) {
        LOGE("nativeTranscribe invalid handle or null audio");
        return nullptr;
    }

    handle->abort_requested.store(false, std::memory_order_release);

    std::lock_guard<std::mutex> lock(handle->mutex);
    if (!handle->ctx) {
        LOGE("nativeTranscribe handle has null ctx");
        return nullptr;
    }

    const jsize n_samples = env->GetArrayLength(audio_samples);
    if (n_samples <= 0) {
        LOGW("nativeTranscribe received 0 samples");
        return nullptr;
    }

    std::vector<float> pcm(static_cast<size_t>(n_samples));
    env->GetFloatArrayRegion(audio_samples, 0, n_samples, pcm.data());

    const std::string lang = jstringToStdString(env, language_code);
    const std::string prompt = jstringToStdString(env, initial_prompt);
    const bool is_music_mode = (music_mode == JNI_TRUE);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::max(1, std::min(static_cast<int>(n_threads), 8));
    params.translate = false;
    // Prevent instrumental intros or blank windows from poisoning subsequent decoding
    params.no_context = true;
    params.no_timestamps = false;
    params.single_segment = false;
    params.print_special = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;

    // Enable token-level timestamps for Viral and Karaoke word-by-word highlighting
    params.token_timestamps = true;
    params.thold_pt = 0.01f;
    params.thold_ptsum = 0.01f;
    params.max_len = 0;
    params.split_on_word = false;

    // Never suppress non-speech tokens (suppress_nst=true drops singing/lyrics over music!)
    params.suppress_nst = false;
    params.greedy.best_of = 1;

    if (is_music_mode) {
        params.suppress_blank = false;
        params.no_speech_thold = 0.99f;
        params.logprob_thold = -2.5f;
        params.entropy_thold = 2.8f;
        params.max_initial_ts = 10.0f;
        params.temperature = 0.0f;
        params.temperature_inc = 0.25f;
        LOGI("Transcribing %d samples in MUSIC/LYRICS mode (lang=%s)", n_samples, lang.c_str());
    } else {
        params.suppress_blank = true;
        params.no_speech_thold = 0.85f;
        params.logprob_thold = -1.5f;
        params.max_initial_ts = 5.0f;
        params.temperature = 0.0f;
        params.temperature_inc = 0.2f;
        LOGI("Transcribing %d samples in standard mode (lang=%s)", n_samples, lang.c_str());
    }

    if (lang.empty() || lang == "auto") {
        params.language = "auto";
        params.detect_language = (detect_language_only == JNI_TRUE);
    } else {
        params.language = lang.c_str();
        params.detect_language = false;
    }

    if (!prompt.empty()) {
        params.initial_prompt = prompt.c_str();
    }

    params.abort_callback = whisperAbortCallback;
    params.abort_callback_user_data = handle;

    ProgressContext pctx;
    if (progress_listener != nullptr) {
        jclass listener_cls = env->GetObjectClass(progress_listener);
        if (listener_cls) {
            pctx.env = env;
            pctx.listener = progress_listener;
            pctx.on_progress = env->GetMethodID(listener_cls, "onProgress", "(I)V");
            pctx.handle = handle;
            if (pctx.on_progress) {
                params.progress_callback = whisperProgressCallback;
                params.progress_callback_user_data = &pctx;
            }
            env->DeleteLocalRef(listener_cls);
        }
    }

    const int rc = whisper_full(handle->ctx, params, pcm.data(), static_cast<int>(pcm.size()));
    const bool was_aborted = handle->abort_requested.load(std::memory_order_acquire);

    // Resolve Kotlin classes
    jclass result_cls = env->FindClass("com/captionai/app/engine/whisper/NativeTranscriptionResult");
    jclass seg_cls = env->FindClass("com/captionai/app/engine/whisper/NativeSegment");
    jclass tok_cls = env->FindClass("com/captionai/app/engine/whisper/NativeToken");
    if (!result_cls || !seg_cls || !tok_cls) {
        LOGE("Failed to find JNI result classes");
        return nullptr;
    }

    jmethodID result_ctor = env->GetMethodID(
            result_cls,
            "<init>",
            "(ILjava/lang/String;Z[Lcom/captionai/app/engine/whisper/NativeSegment;)V");
    jmethodID seg_ctor = env->GetMethodID(
            seg_cls,
            "<init>",
            "(JJ[B[Lcom/captionai/app/engine/whisper/NativeToken;)V");
    jmethodID tok_ctor = env->GetMethodID(
            tok_cls,
            "<init>",
            "(JJ[BF)V");

    const int detected_lang_id = whisper_full_lang_id(handle->ctx);
    const char * detected_lang_str = (detected_lang_id >= 0) ? whisper_lang_str(detected_lang_id) : "unknown";
    jstring j_lang = env->NewStringUTF(detected_lang_str ? detected_lang_str : "unknown");

    if (rc != 0 || was_aborted) {
        LOGW("whisper_full exited rc=%d aborted=%d", rc, was_aborted ? 1 : 0);
        jobjectArray empty_segs = env->NewObjectArray(0, seg_cls, nullptr);
        return env->NewObject(result_cls, result_ctor, static_cast<jint>(rc), j_lang,
                              was_aborted ? JNI_TRUE : JNI_FALSE, empty_segs);
    }

    const int n_segments = whisper_full_n_segments(handle->ctx);
    const whisper_token eot = whisper_token_eot(handle->ctx);
    jobjectArray seg_array = env->NewObjectArray(n_segments, seg_cls, nullptr);

    for (int i = 0; i < n_segments; ++i) {
        // whisper timestamps are in centiseconds (10ms units) -> convert to ms
        const int64_t t0_ms = whisper_full_get_segment_t0(handle->ctx, i) * 10LL;
        const int64_t t1_ms = whisper_full_get_segment_t1(handle->ctx, i) * 10LL;
        const char * seg_text_raw = whisper_full_get_segment_text(handle->ctx, i);
        const std::string seg_text = seg_text_raw ? trimUtf8(seg_text_raw) : std::string();
        jbyteArray j_seg_bytes = toByteArray(env, seg_text);

        const int n_tokens = whisper_full_n_tokens(handle->ctx, i);
        std::vector<jobject> token_objs;
        token_objs.reserve(static_cast<size_t>(n_tokens));

        for (int t = 0; t < n_tokens; ++t) {
            const whisper_token_data td = whisper_full_get_token_data(handle->ctx, i, t);
            const char * ttext = whisper_full_get_token_text(handle->ctx, i, t);
            if (isSpecialWhisperToken(ttext, td.id, eot)) {
                continue;
            }
            const int64_t tok_t0_ms = std::max<int64_t>(t0_ms, td.t0 * 10LL);
            const int64_t tok_t1_ms = std::max<int64_t>(tok_t0_ms, td.t1 * 10LL);
            jbyteArray j_tok_bytes = toByteArray(env, ttext);
            jobject tok_obj = env->NewObject(tok_cls, tok_ctor, tok_t0_ms, tok_t1_ms, j_tok_bytes, td.p);
            env->DeleteLocalRef(j_tok_bytes);
            if (tok_obj) {
                token_objs.push_back(tok_obj);
            }
        }

        jobjectArray tok_array = env->NewObjectArray(
                static_cast<jsize>(token_objs.size()), tok_cls, nullptr);
        for (size_t k = 0; k < token_objs.size(); ++k) {
            env->SetObjectArrayElement(tok_array, static_cast<jsize>(k), token_objs[k]);
            env->DeleteLocalRef(token_objs[k]);
        }

        jobject seg_obj = env->NewObject(seg_cls, seg_ctor, t0_ms, t1_ms, j_seg_bytes, tok_array);
        env->SetObjectArrayElement(seg_array, i, seg_obj);

        env->DeleteLocalRef(j_seg_bytes);
        env->DeleteLocalRef(tok_array);
        env->DeleteLocalRef(seg_obj);
    }

    LOGI("whisper_full completed: lang=%s segments=%d", detected_lang_str ? detected_lang_str : "?", n_segments);
    return env->NewObject(result_cls, result_ctor, static_cast<jint>(0), j_lang, JNI_FALSE, seg_array);
}

} // extern "C"
