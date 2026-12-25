/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * FFmpeg's decoders for what the phone has none for. Two parts: this one turns packets into pictures or sound,
 * screen.c shows the pictures. The Java side is Soft.java.
 */
#include <jni.h>
#include <string.h>

#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/mem.h>
#include <libavutil/pixdesc.h>
#include <libswresample/swresample.h>

#define JAVA(result, name) JNIEXPORT result JNICALL Java_org_xbmc_kore_player_Soft_##name

/* What the calls answer, the same numbers are in Soft.java */
enum { DONE = 0, AGAIN = 1, END = 2 };

typedef struct {
    AVCodecContext *codec;
    AVPacket *packet;
    /* Sound only */
    AVFrame *frame;
    SwrContext *convert;
    AVChannelLayout layout;
    int rate, format, as_float;
    uint8_t *sound;
    int size, room;
} Decoder;

static void drop(Decoder *d) {
    if (!d) return;
    avcodec_free_context(&d->codec);
    av_packet_free(&d->packet);
    av_frame_free(&d->frame);
    swr_free(&d->convert);
    av_channel_layout_uninit(&d->layout);
    av_free(d->sound);
    av_free(d);
}

JAVA(jstring, version)(JNIEnv *env, jclass c) {
    return (*env)->NewStringUTF(env, av_version_info());
}

JAVA(jboolean, has)(JNIEnv *env, jclass c, jstring name) {
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    if (!n) return JNI_FALSE;
    const AVCodec *codec = avcodec_find_decoder_by_name(n);
    (*env)->ReleaseStringUTFChars(env, name, n);
    return codec != NULL;
}

JAVA(jstring, error)(JNIEnv *env, jclass c, jint code) {
    char text[AV_ERROR_MAX_STRING_SIZE] = "";
    av_strerror(code, text, sizeof text);
    return (*env)->NewStringUTF(env, text);
}

/** a and b: width and height of a picture, channels and sample rate of a sound. 0 if it doesn't work */
JAVA(jlong, open)(JNIEnv *env, jclass c, jstring name, jbyteArray extra, jint threads, jint a, jint b, jboolean as_float) {
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    if (!n) return 0;
    const AVCodec *codec = avcodec_find_decoder_by_name(n);
    (*env)->ReleaseStringUTFChars(env, name, n);
    if (!codec) return 0;

    Decoder *d = av_mallocz(sizeof *d);
    if (!d) return 0;
    d->codec = avcodec_alloc_context3(codec);
    d->packet = av_packet_alloc();
    d->frame = av_frame_alloc();
    if (!d->codec || !d->packet || !d->frame) goto no;
    if (extra) {
        jsize size = (*env)->GetArrayLength(env, extra);
        d->codec->extradata = av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!d->codec->extradata) goto no;
        d->codec->extradata_size = size;
        (*env)->GetByteArrayRegion(env, extra, 0, size, (jbyte *) d->codec->extradata);
    }
    d->codec->pkt_timebase = (AVRational) {1, 1000000};
    if (codec->type == AVMEDIA_TYPE_VIDEO) {
        d->codec->width = d->codec->coded_width = a;
        d->codec->height = d->codec->coded_height = b;
        d->codec->thread_count = threads;
        d->codec->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
    } else {
        if (a > 0) av_channel_layout_default(&d->codec->ch_layout, a);
        d->codec->sample_rate = b;
        d->as_float = as_float;
        d->codec->request_sample_fmt = as_float ? AV_SAMPLE_FMT_FLT : AV_SAMPLE_FMT_S16;
    }
    if (avcodec_open2(d->codec, codec, NULL) < 0) goto no;
    return (jlong) (intptr_t) d;
no:
    drop(d);
    return 0;
}

JAVA(void, close)(JNIEnv *env, jclass c, jlong decoder) {
    drop((Decoder *) (intptr_t) decoder);
}

JAVA(void, flush)(JNIEnv *env, jclass c, jlong decoder) {
    avcodec_flush_buffers(((Decoder *) (intptr_t) decoder)->codec);
}

static int fill(JNIEnv *env, Decoder *d, jobject data, jint offset, jint size, jlong time) {
    const uint8_t *from = (*env)->GetDirectBufferAddress(env, data);
    if (!from) return AVERROR(EINVAL);
    int r = av_new_packet(d->packet, size);
    if (r < 0) return r;
    memcpy(d->packet->data, from + offset, size);
    /* Some files (AVI) only know the order of decoding. With the time in both places FFmpeg finds out which one is right */
    d->packet->pts = d->packet->dts = time;
    return 0;
}

/* ---- Pictures */

/** DONE, AGAIN (there are pictures to be taken first), or an error. No data: that was the last one */
JAVA(jint, send)(JNIEnv *env, jclass c, jlong decoder, jobject data, jint offset, jint size, jlong time, jint hurry) {
    Decoder *d = (Decoder *) (intptr_t) decoder;
    /* 1, too slow: without the finishing touch where nothing else builds on it. 2, on the way to the place somebody jumped
     * to: only what the pictures there are made of */
    d->codec->skip_loop_filter = hurry ? AVDISCARD_NONREF : AVDISCARD_DEFAULT;
    d->codec->skip_frame = hurry > 1 ? AVDISCARD_NONREF : AVDISCARD_DEFAULT;
    int r = 0;
    if (data) r = fill(env, d, data, offset, size, time);
    if (r >= 0) r = avcodec_send_packet(d->codec, data ? d->packet : NULL);
    av_packet_unref(d->packet);
    return r == AVERROR(EAGAIN) ? AGAIN : r == AVERROR_EOF ? DONE : r;
}

/** Into about: the picture (to be given back with forget), its time, width, height, pixel shape (twice) */
JAVA(jint, receive)(JNIEnv *env, jclass c, jlong decoder, jlongArray about) {
    Decoder *d = (Decoder *) (intptr_t) decoder;
    AVFrame *f = av_frame_alloc();
    if (!f) return AVERROR(ENOMEM);
    int r = avcodec_receive_frame(d->codec, f);
    if (r < 0) {
        av_frame_free(&f);
        return r == AVERROR(EAGAIN) ? AGAIN : r == AVERROR_EOF ? END : r;
    }
    int64_t time = f->best_effort_timestamp != AV_NOPTS_VALUE ? f->best_effort_timestamp : f->pts;
    jlong v[6] = {(jlong) (intptr_t) f, time == AV_NOPTS_VALUE ? 0 : time, f->width, f->height,
                  f->sample_aspect_ratio.num, f->sample_aspect_ratio.den};
    (*env)->SetLongArrayRegion(env, about, 0, 6, v);
    return DONE;
}

JAVA(void, forget)(JNIEnv *env, jclass c, jlong picture) {
    AVFrame *f = (AVFrame *) (intptr_t) picture;
    av_frame_free(&f);
}

/** For the report: how the picture's pixels are stored */
JAVA(jstring, pixels)(JNIEnv *env, jclass c, jlong picture) {
    const char *n = av_get_pix_fmt_name(((AVFrame *) (intptr_t) picture)->format);
    return (*env)->NewStringUTF(env, n ? n : "?");
}

/* ---- Sound */

static int add(Decoder *d) {
    AVFrame *f = d->frame;
    if (!d->convert || d->rate != f->sample_rate || d->format != f->format
        || av_channel_layout_compare(&d->layout, &f->ch_layout)) {
        /* Different in the middle: what's there already has to go out as it was */
        if (d->convert && d->size > 0) return AVERROR(EAGAIN);
        swr_free(&d->convert);
        int r = av_channel_layout_copy(&d->layout, &f->ch_layout);
        if (r >= 0) r = swr_alloc_set_opts2(&d->convert, &f->ch_layout, d->as_float ? AV_SAMPLE_FMT_FLT : AV_SAMPLE_FMT_S16,
                                            f->sample_rate, &f->ch_layout, f->format, f->sample_rate, 0, NULL);
        if (r >= 0) r = swr_init(d->convert);
        if (r < 0) return r;
        d->rate = f->sample_rate;
        d->format = f->format;
    }
    int each = d->layout.nb_channels * (d->as_float ? 4 : 2);
    int samples = swr_get_out_samples(d->convert, f->nb_samples);
    if (samples < 0) return samples;
    if (d->size + samples * each > d->room) {
        int room = 2 * (d->size + samples * each);
        uint8_t *more = av_realloc(d->sound, room);
        if (!more) return AVERROR(ENOMEM);
        d->sound = more;
        d->room = room;
    }
    uint8_t *to = d->sound + d->size;
    samples = swr_convert(d->convert, &to, samples, (const uint8_t **) f->extended_data, f->nb_samples);
    if (samples < 0) return samples;
    d->size += samples * each;
    return 0;
}

/** How many bytes of sound came out of it (to be taken with take), or an error */
JAVA(jint, decode)(JNIEnv *env, jclass c, jlong decoder, jobject data, jint offset, jint size, jlong time) {
    Decoder *d = (Decoder *) (intptr_t) decoder;
    d->size = 0;
    int r = fill(env, d, data, offset, size, time);
    if (r >= 0) r = avcodec_send_packet(d->codec, d->packet);
    av_packet_unref(d->packet);
    if (r < 0) return r;
    while ((r = avcodec_receive_frame(d->codec, d->frame)) >= 0) {
        r = add(d);
        av_frame_unref(d->frame);
        if (r < 0 && r != AVERROR(EAGAIN)) return r;
    }
    return r == AVERROR(EAGAIN) || r == AVERROR_EOF ? d->size : r;
}

JAVA(void, take)(JNIEnv *env, jclass c, jlong decoder, jobject into) {
    Decoder *d = (Decoder *) (intptr_t) decoder;
    void *to = (*env)->GetDirectBufferAddress(env, into);
    if (to && (*env)->GetDirectBufferCapacity(env, into) >= d->size) memcpy(to, d->sound, d->size);
}

JAVA(jint, channels)(JNIEnv *env, jclass c, jlong decoder) {
    return ((Decoder *) (intptr_t) decoder)->layout.nb_channels;
}

JAVA(jint, rate)(JNIEnv *env, jclass c, jlong decoder) {
    return ((Decoder *) (intptr_t) decoder)->rate;
}
