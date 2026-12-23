#include <jni.h>
#include <android/log.h>
#include <limits.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "neutts.h"

#define LOG_TAG "NeuVoiceJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static inline int16_t float_to_int16(float sample) {
    if (sample > 1.0f) sample = 1.0f;
    if (sample < -1.0f) sample = -1.0f;
    float scaled = sample * 32767.0f;
    if (scaled >= 32767.0f) return INT16_MAX;
    if (scaled <= -32768.0f) return INT16_MIN;
    return (int16_t)lrintf(scaled);
}

typedef struct {
    JNIEnv *env;
    jobject callback;
    jmethodID on_audio_mid;
    int stopped;
    int exception_thrown;
} stream_ctx_t;

static int on_audio_trampoline(const float *samples, size_t n_samples, void *user) {
    stream_ctx_t *ctx = (stream_ctx_t *)user;
    if (ctx == NULL || ctx->stopped) {
        return 0;
    }
    if (samples == NULL || n_samples == 0) {
        return 1;
    }

    JNIEnv *env = ctx->env;
    const size_t max_chunk = 16384;
    size_t offset = 0;

    while (offset < n_samples) {
        size_t chunk = n_samples - offset;
        if (chunk > max_chunk) {
            chunk = max_chunk;
        }
        if (chunk > (size_t)INT_MAX) {
            chunk = (size_t)INT_MAX;
        }

        jshortArray pcm_array = (*env)->NewShortArray(env, (jsize)chunk);
        if (pcm_array == NULL) {
            LOGE("NewShortArray failed for %zu samples", chunk);
            ctx->stopped = 1;
            return 0;
        }

        int16_t stack_buf[4096];
        int16_t *buf = stack_buf;
        if (chunk > 4096) {
            buf = (int16_t *)malloc(chunk * sizeof(int16_t));
            if (buf == NULL) {
                (*env)->DeleteLocalRef(env, pcm_array);
                LOGE("malloc failed for %zu samples", chunk);
                ctx->stopped = 1;
                return 0;
            }
        }

        for (size_t i = 0; i < chunk; ++i) {
            buf[i] = float_to_int16(samples[offset + i]);
        }

        (*env)->SetShortArrayRegion(env, pcm_array, 0, (jsize)chunk, (const jshort *)buf);
        if (buf != stack_buf) {
            free(buf);
        }

        jboolean keep_going = (*env)->CallBooleanMethod(env, ctx->callback, ctx->on_audio_mid, pcm_array);
        (*env)->DeleteLocalRef(env, pcm_array);

        if ((*env)->ExceptionCheck(env)) {
            ctx->stopped = 1;
            ctx->exception_thrown = 1;
            return 0;
        }

        if (!keep_going) {
            ctx->stopped = 1;
            return 0;
        }

        offset += chunk;
    }

    return 1;
}

JNIEXPORT jstring JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeVersion(JNIEnv *env, jclass clazz) {
    const char *ver = neutts_version();
    return (*env)->NewStringUTF(env, ver != NULL ? ver : "");
}

JNIEXPORT jstring JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeLastError(JNIEnv *env, jclass clazz) {
    const char *err = neutts_last_error();
    return (*env)->NewStringUTF(env, err != NULL ? err : "");
}

JNIEXPORT jint JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeSampleRate(JNIEnv *env, jclass clazz) {
    return (jint)NEUTTS_SAMPLE_RATE;
}

JNIEXPORT jlong JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeModelOpen(
    JNIEnv *env,
    jclass clazz,
    jstring backbone_path,
    jstring decoder_path,
    jstring data_dir,
    jint n_threads
) {
    if (backbone_path == NULL || decoder_path == NULL) {
        LOGE("nativeModelOpen: null path");
        return 0;
    }

    const char *c_backbone = (*env)->GetStringUTFChars(env, backbone_path, NULL);
    const char *c_decoder = (*env)->GetStringUTFChars(env, decoder_path, NULL);
    const char *c_data_dir = data_dir != NULL ? (*env)->GetStringUTFChars(env, data_dir, NULL) : NULL;

    neutts_options opts = neutts_options_default();
    opts.n_threads = (int)n_threads;
    opts.data_dir = c_data_dir;
    opts.neural_engine = NEUTTS_NEURAL_ENGINE_OFF;
    opts.telemetry = 0;

    neutts_model *model = NULL;
    neutts_status st = neutts_model_open(c_backbone, c_decoder, &opts, &model);

    if (c_backbone != NULL) (*env)->ReleaseStringUTFChars(env, backbone_path, c_backbone);
    if (c_decoder != NULL) (*env)->ReleaseStringUTFChars(env, decoder_path, c_decoder);
    if (c_data_dir != NULL) (*env)->ReleaseStringUTFChars(env, data_dir, c_data_dir);

    if (st != NEUTTS_OK || model == NULL) {
        const char *err = neutts_last_error();
        LOGE("neutts_model_open failed (status=%d): %s", (int)st, err != NULL ? err : "unknown");
        return 0;
    }

    LOGI("neutts_model_open succeeded (version=%s)", neutts_version());
    return (jlong)(intptr_t)model;
}

JNIEXPORT void JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeModelClose(
    JNIEnv *env,
    jclass clazz,
    jlong model_ptr
) {
    neutts_model *model = (neutts_model *)(intptr_t)model_ptr;
    if (model != NULL) {
        neutts_model_close(model);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeSupportsLanguage(
    JNIEnv *env,
    jclass clazz,
    jlong model_ptr,
    jstring language
) {
    neutts_model *model = (neutts_model *)(intptr_t)model_ptr;
    if (model == NULL || language == NULL) {
        return JNI_FALSE;
    }
    const char *c_lang = (*env)->GetStringUTFChars(env, language, NULL);
    int supported = neutts_supports_language(model, c_lang);
    if (c_lang != NULL) (*env)->ReleaseStringUTFChars(env, language, c_lang);
    return supported ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeVoiceOpen(
    JNIEnv *env,
    jclass clazz,
    jlong model_ptr,
    jstring voice_path,
    jstring transcript,
    jstring language
) {
    neutts_model *model = (neutts_model *)(intptr_t)model_ptr;
    if (model == NULL || voice_path == NULL || transcript == NULL || language == NULL) {
        LOGE("nativeVoiceOpen: null argument");
        return 0;
    }

    const char *c_voice = (*env)->GetStringUTFChars(env, voice_path, NULL);
    const char *c_transcript = (*env)->GetStringUTFChars(env, transcript, NULL);
    const char *c_lang = (*env)->GetStringUTFChars(env, language, NULL);

    neutts_voice *voice = NULL;
    neutts_status st = neutts_voice_open(model, c_voice, c_transcript, c_lang, &voice);

    if (c_voice != NULL) (*env)->ReleaseStringUTFChars(env, voice_path, c_voice);
    if (c_transcript != NULL) (*env)->ReleaseStringUTFChars(env, transcript, c_transcript);
    if (c_lang != NULL) (*env)->ReleaseStringUTFChars(env, language, c_lang);

    if (st != NEUTTS_OK || voice == NULL) {
        const char *err = neutts_last_error();
        LOGE("neutts_voice_open failed (status=%d): %s", (int)st, err != NULL ? err : "unknown");
        return 0;
    }

    return (jlong)(intptr_t)voice;
}

JNIEXPORT void JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeVoiceClose(
    JNIEnv *env,
    jclass clazz,
    jlong voice_ptr
) {
    neutts_voice *voice = (neutts_voice *)(intptr_t)voice_ptr;
    if (voice != NULL) {
        neutts_voice_close(voice);
    }
}

JNIEXPORT jint JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeVoiceCreateEx(
    JNIEnv *env,
    jclass clazz,
    jlong model_ptr,
    jstring encoder_path,
    jfloatArray samples_arr,
    jint sample_rate,
    jstring transcript,
    jstring language,
    jstring out_path,
    jintArray out_warnings
) {
    neutts_model *model = (neutts_model *)(intptr_t)model_ptr;
    if (model == NULL || encoder_path == NULL || samples_arr == NULL ||
        transcript == NULL || language == NULL || out_path == NULL) {
        return (jint)NEUTTS_ERR_INVALID_ARG;
    }

    jsize n_samples = (*env)->GetArrayLength(env, samples_arr);
    if (n_samples <= 0) {
        return (jint)NEUTTS_ERR_INVALID_ARG;
    }

    jfloat *samples = (*env)->GetFloatArrayElements(env, samples_arr, NULL);
    if (samples == NULL) {
        return (jint)NEUTTS_ERR_OUT_OF_MEMORY;
    }

    const char *c_encoder = (*env)->GetStringUTFChars(env, encoder_path, NULL);
    const char *c_transcript = (*env)->GetStringUTFChars(env, transcript, NULL);
    const char *c_lang = (*env)->GetStringUTFChars(env, language, NULL);
    const char *c_out = (*env)->GetStringUTFChars(env, out_path, NULL);

    uint32_t warnings = 0;
    neutts_status st = neutts_voice_create_ex(
        model,
        c_encoder,
        (const float *)samples,
        (size_t)n_samples,
        (int)sample_rate,
        c_transcript,
        c_lang,
        c_out,
        &warnings
    );

    if (c_encoder != NULL) (*env)->ReleaseStringUTFChars(env, encoder_path, c_encoder);
    if (c_transcript != NULL) (*env)->ReleaseStringUTFChars(env, transcript, c_transcript);
    if (c_lang != NULL) (*env)->ReleaseStringUTFChars(env, language, c_lang);
    if (c_out != NULL) (*env)->ReleaseStringUTFChars(env, out_path, c_out);
    (*env)->ReleaseFloatArrayElements(env, samples_arr, samples, JNI_ABORT);

    if (out_warnings != NULL && (*env)->GetArrayLength(env, out_warnings) >= 1) {
        jint w = (jint)warnings;
        (*env)->SetIntArrayRegion(env, out_warnings, 0, 1, &w);
    }

    if (st != NEUTTS_OK) {
        const char *err = neutts_last_error();
        LOGE("neutts_voice_create_ex failed (status=%d): %s", (int)st, err != NULL ? err : "unknown");
    }

    return (jint)st;
}

JNIEXPORT jint JNICALL
Java_com_neuvoice_tts_engine_NeuTtsNative_nativeSynthesizeStream(
    JNIEnv *env,
    jclass clazz,
    jlong model_ptr,
    jlong voice_ptr,
    jstring text,
    jstring language,
    jlong seed,
    jobject callback,
    jbooleanArray out_cut_short
) {
    neutts_model *model = (neutts_model *)(intptr_t)model_ptr;
    neutts_voice *voice = (neutts_voice *)(intptr_t)voice_ptr;
    if (model == NULL || voice == NULL || text == NULL || language == NULL || callback == NULL) {
        return (jint)NEUTTS_ERR_INVALID_ARG;
    }

    jclass cb_class = (*env)->GetObjectClass(env, callback);
    if (cb_class == NULL) {
        return (jint)NEUTTS_ERR_INTERNAL;
    }
    jmethodID on_audio_mid = (*env)->GetMethodID(env, cb_class, "onAudio", "([S)Z");
    (*env)->DeleteLocalRef(env, cb_class);
    if (on_audio_mid == NULL) {
        return (jint)NEUTTS_ERR_INTERNAL;
    }

    const char *c_text = (*env)->GetStringUTFChars(env, text, NULL);
    const char *c_lang = (*env)->GetStringUTFChars(env, language, NULL);

    stream_ctx_t ctx;
    ctx.env = env;
    ctx.callback = callback;
    ctx.on_audio_mid = on_audio_mid;
    ctx.stopped = 0;
    ctx.exception_thrown = 0;

    neutts_audio *audio = NULL;
    neutts_status st = neutts_synthesize_stream(
        model,
        voice,
        c_text,
        c_lang,
        (uint64_t)seed,
        on_audio_trampoline,
        &ctx,
        &audio
    );

    if (c_text != NULL) (*env)->ReleaseStringUTFChars(env, text, c_text);
    if (c_lang != NULL) (*env)->ReleaseStringUTFChars(env, language, c_lang);

    int cut_short = 0;
    if (audio != NULL) {
        cut_short = neutts_audio_cut_short(audio);
        neutts_audio_free(audio);
    }

    if (out_cut_short != NULL && (*env)->GetArrayLength(env, out_cut_short) >= 1) {
        jboolean cs = cut_short ? JNI_TRUE : JNI_FALSE;
        (*env)->SetBooleanArrayRegion(env, out_cut_short, 0, 1, &cs);
    }

    if (st != NEUTTS_OK) {
        const char *err = neutts_last_error();
        LOGE("neutts_synthesize_stream failed (status=%d): %s", (int)st, err != NULL ? err : "unknown");
    }

    return (jint)st;
}
