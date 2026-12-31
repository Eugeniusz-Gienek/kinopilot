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
package org.xbmc.kore.player;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;
import android.util.SparseArray;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.DataReader;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.MediaFormatUtil;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.extractor.DefaultExtractorInput;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.SeekPoint;
import androidx.media3.extractor.TrackOutput;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Listens to a video or a song to find out how loud it is where (see Wave), while the player plays it. For that it reads the
 * same file a second time, so it does it only when it may (see Go), and it knows when it's enough: clips and songs are
 * listened to from the beginning to the end, but from a long film it takes a short piece out of every few seconds.
 *
 * For a thread of its own. One reader for one time.
 */
@OptIn(markerClass = UnstableApi.class)
final class WaveReader implements ExtractorOutput {
    interface Go {
        /** The player has enough for a while */
        boolean now();

        /** Nobody wants to know anymore */
        boolean over();
    }

    /** It didn't work out this time. The other ways to end are in Wave.State */
    static final class Stopped extends IOException { }

    /** Nothing in there can be heard with what's on this phone */
    private static final class NoSound extends IOException { }

    private static final long MB = 1_000_000, SECOND_US = 1_000_000;
    /** Up to that length, and that size, all of it */
    static final long WHOLE_US = 25 * 60 * SECOND_US;
    private static final long WHOLE_HERE = 3000 * MB, WHOLE_NETWORK = 1500 * MB;
    /** And from the others so many pieces, which are so big together */
    private static final int PIECES = 360;
    private static final long PIECES_HERE = 500 * MB, PIECES_NETWORK = 250 * MB;
    private static final long PIECE_LEAST_US = 400_000, PIECE_MOST_US = SECOND_US;
    /** The first round has so many of them in between, the next ones fill the gaps: the whole of it takes shape soon */
    private static final int COARSE = 8;
    /** A piece begins with a whole picture, and that's a big one */
    private static final long PICTURE = MB / 2;
    /** From a server: that much in a second, and so much at once. Others may want to have something from it, too */
    private static final long NETWORK_SPEED = 16 * MB, NETWORK_AT_ONCE = 8 * MB;
    private static final int WAIT_MS = 100, TRIES = 3, NOTHING_READ = 64 << 10;

    private final Uri uri;
    private final DataSource source;
    private final ExtractorsFactory files;
    private final Wave wave;
    private final long lengthUs;
    private final boolean network;
    private final Go go;

    private Extractor extractor;
    private ExtractorInput input;
    private final PositionHolder where = new PositionHolder();
    private long size = C.LENGTH_UNSET;
    /** How much is asked for at once */
    private long piece = C.LENGTH_UNSET;
    @Nullable private SeekMap places;
    private final SparseArray<TrackOutput> tracks = new SparseArray<>();
    private boolean allTracks;
    private int sounds, unheard;
    @Nullable private Sound sound;
    private final byte[] waste = new byte[NOTHING_READ];

    private long credit = NETWORK_AT_ONCE, creditAt = SystemClock.elapsedRealtime();

    private WaveReader(Uri uri, DataSource source, ExtractorsFactory files, Wave wave, long lengthMs, boolean network, Go go) {
        this.uri = uri;
        this.source = source;
        this.files = files;
        this.wave = wave;
        lengthUs = lengthMs * 1000;
        this.network = network;
        this.go = go;
    }

    /** What the wave knows already isn't read again. In the end it's done, or there's none */
    static void read(Uri uri, DataSource.Factory sources, ExtractorsFactory files, Wave wave, long lengthMs, boolean network, Go go) throws IOException {
        for (int tries = 1; ; tries++) {
            WaveReader r = new WaveReader(uri, sources.createDataSource(), files, wave, lengthMs, network, go);
            try {
                r.listen();
                wave.is(Wave.State.DONE);
                return;
            } catch (NoSound e) {
                wave.is(Wave.State.NONE);
                return;
            } catch (Stopped e) {
                throw e;
            } catch (IOException e) {
                // The connection was gone for a moment
                if (tries == TRIES) throw e;
                SystemClock.sleep(500L << tries);
            } catch (RuntimeException e) {
                // A damaged file, or a decoder that doesn't want to
                throw new IOException(e);
            } finally {
                r.close();
            }
        }
    }

    private void close() {
        if (extractor != null) extractor.release();
        if (sound != null) sound.close();
        shut();
    }

    private void shut() {
        try {
            source.close();
        } catch (IOException ignored) {
            // Nobody needs it anymore
        }
    }

    /** Most: more than that isn't needed from there (C.LENGTH_UNSET: up to the end). A server has less to do then */
    private void open(long at) throws IOException {
        shut();
        long most = piece == C.LENGTH_UNSET || size == C.LENGTH_UNSET || at + piece >= size ? C.LENGTH_UNSET : piece;
        long left = source.open(new DataSpec.Builder().setUri(uri).setPosition(at).setLength(most).build());
        if (left != C.LENGTH_UNSET && most == C.LENGTH_UNSET) size = at + left;
        input = new DefaultExtractorInput(source, at, left == C.LENGTH_UNSET ? C.LENGTH_UNSET : at + left);
    }

    private void listen() throws IOException {
        turn();
        open(0);
        for (Extractor e : files.createExtractors(uri, source.getResponseHeaders())) {
            boolean is = false;
            try {
                is = e.sniff(input);
            } catch (EOFException ignored) {
                // Too short to be that
            }
            input.resetPeekPosition();
            if (!is) continue;
            extractor = e;
            break;
        }
        if (extractor == null) throw new NoSound();
        extractor.init(this);
        while (places == null || !allTracks) if (!step()) throw new NoSound();
        boolean jumps = places.isSeekable();
        if (lengthUs <= WHOLE_US && (size == C.LENGTH_UNSET || size <= (network ? WHOLE_NETWORK : WHOLE_HERE))) whole(jumps);
        else if (jumps) pieces();
        else throw new NoSound();
    }

    private void whole(boolean jumps) throws IOException {
        int from = wave.unknown(0);
        if (from >= Wave.SPOTS) return;
        // Somebody has been here before, but not up to the end
        if (from > 0 && jumps) jump(Wave.time(from, lengthUs));
        try {
            while (step()) if (heard() > lengthUs) break;
        } catch (EOFException e) {
            // A file that ends too early: the player shows what's there, too
            if (heard() == 0) throw e;
        }
        if (sound == null) throw new NoSound();
        sound.finish();
        // The sound ends before the picture does
        wave.silence(0, Wave.SPOTS);
    }

    private void pieces() throws IOException {
        long apart = lengthUs / PIECES;
        Set<Long> been = new HashSet<>();
        long bytes = (network ? PIECES_NETWORK : PIECES_HERE) / PIECES;
        long length = size == C.LENGTH_UNSET ? PIECE_LEAST_US : Math.max(PIECE_LEAST_US, Math.min(Math.min(apart, PIECE_MOST_US), (long) ((double) bytes / size * lengthUs)));
        if (size != C.LENGTH_UNSET) piece = PICTURE + 2 * (long) ((double) length / lengthUs * size);
        // 0, 8, 16... then 4, 12, 20... then 2, 6, 10... and the odd ones
        for (int gap = COARSE, first = 0; gap > 0; first = gap /= 2) {
            for (int n = first; n < PIECES; n += first == 0 ? gap : 2 * gap) {
                long want = apart * n + apart / 2;
                if (wave.knows(Wave.spot(want, lengthUs))) continue;
                // Some have only a few places to jump to
                if (!been.add(place(want).timeUs)) continue;
                long is = jump(want);
                try {
                    while (heard() < is + length) if (!step()) break;
                } catch (EOFException e) {
                    // That was all it had asked for, in the middle of something
                }
                if (sound == null) throw new NoSound();
                sound.pause();
            }
        }
    }

    /** How far it has listened since the last jump */
    private long heard() {
        return sound == null ? 0 : sound.at;
    }

    /** The last one before that where one can begin */
    private SeekPoint place(long timeUs) {
        return places == null ? SeekPoint.START : places.getSeekPoints(timeUs).first;
    }

    /** The answer is where that is */
    private long jump(long timeUs) throws IOException {
        SeekPoint to = place(timeUs);
        turn();
        open(to.position);
        extractor.seek(to.position, to.timeUs);
        if (sound != null) sound.jumped(to.timeUs);
        return to.timeUs;
    }

    /** A little further. False: that was the end */
    private boolean step() throws IOException {
        turn();
        long at = input.getPosition();
        int is = extractor.read(input, where);
        credit -= input.getPosition() - at;
        if (is == Extractor.RESULT_SEEK) open(where.position);
        // There's sound, but nothing that can play it
        if (allTracks && (sounds == 0 || sound == null && unheard == sounds)) throw new NoSound();
        return is != Extractor.RESULT_END_OF_INPUT;
    }

    /** The player comes first */
    private void turn() throws IOException {
        while (true) {
            if (go.over() || Thread.interrupted()) throw new Stopped();
            long now = SystemClock.elapsedRealtime();
            if (go.now()) {
                credit = Math.min(NETWORK_AT_ONCE, credit + (now - creditAt) * NETWORK_SPEED / 1000);
                creditAt = now;
                if (!network || credit > 0) return;
                SystemClock.sleep(Math.max(1, Math.min(WAIT_MS, -credit * 1000 / NETWORK_SPEED)));
            } else {
                creditAt = now;
                SystemClock.sleep(WAIT_MS);
            }
        }
    }

    // ---- What's found in the file

    @NonNull
    @Override
    public TrackOutput track(int id, int type) {
        TrackOutput t = tracks.get(id);
        if (t != null) return t;
        t = type == C.TRACK_TYPE_AUDIO ? new Sound() : new Rest();
        if (type == C.TRACK_TYPE_AUDIO) sounds++;
        tracks.put(id, t);
        return t;
    }

    @Override
    public void endTracks() {
        allTracks = true;
    }

    @Override
    public void seekMap(@NonNull SeekMap map) {
        places = map;
    }

    /** Pictures and texts: nobody looks at them here */
    private class Rest implements TrackOutput {
        @Override
        public void format(@NonNull Format f) { }

        @Override
        public int sampleData(@NonNull DataReader in, int length, boolean mayEnd, int part) throws IOException {
            return end(in.read(waste, 0, Math.min(waste.length, length)), mayEnd);
        }

        @Override
        public void sampleData(@NonNull ParsableByteArray data, int length, int part) {
            data.skipBytes(length);
        }

        @Override
        public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData crypto) { }

        int end(int read, boolean mayEnd) throws EOFException {
            if (read == C.RESULT_END_OF_INPUT && !mayEnd) throw new EOFException();
            return read;
        }
    }

    /** The first one that can be heard is the one. It may be another language than what plays, but that's as loud */
    private final class Sound extends Rest {
        @Nullable private Format format;
        @Nullable private Decoder decoder;
        private boolean tried;
        private byte[] data = new byte[8192];
        private int end;
        /** Where it is, and up to where there was something to hear. Below 0 after a jump: it may begin a little later than that */
        long at;
        private long until;

        @Override
        public void format(@NonNull Format f) {
            if (sound != null && sound != this || f.equals(format)) return;
            boolean same = format != null && Util.areEqual(f.sampleMimeType, format.sampleMimeType) && f.initializationDataEquals(format)
                           && f.channelCount == format.channelCount && f.sampleRate == format.sampleRate;
            format = f;
            if (same) return;
            if (decoder != null) decoder.close();
            decoder = Decoder.open(f, this::pcm);
            if (decoder != null) sound = this;
            else if (!tried) unheard++;
            tried = true;
        }

        void close() {
            if (decoder != null) decoder.close();
            decoder = null;
        }

        void jumped(long to) {
            at = to;
            until = -1;
            end = 0;
        }

        /** What's still in the decoder comes out, and then it's ready for something else */
        void pause() {
            if (decoder != null) decoder.pause();
        }

        void finish() {
            if (decoder != null) decoder.finish();
        }

        private void room(int more) {
            if (end + more > data.length) data = Arrays.copyOf(data, Math.max(end + more, data.length * 2));
        }

        @Override
        public int sampleData(@NonNull DataReader in, int length, boolean mayEnd, int part) throws IOException {
            if (sound != this) return super.sampleData(in, length, mayEnd, part);
            room(length);
            int n = end(in.read(data, end, length), mayEnd);
            if (n > 0) end += n;
            return n;
        }

        @Override
        public void sampleData(@NonNull ParsableByteArray from, int length, int part) {
            if (sound != this) {
                super.sampleData(from, length, part);
                return;
            }
            room(length);
            from.readBytes(data, end, length);
            end += length;
        }

        @Override
        public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData crypto) {
            if (sound != this || decoder == null) return;
            int from = end - offset - size, length = size;
            if (from < 0) {
                end = 0;
                return;
            }
            // There's more in it than the sound itself: how long that is comes first
            if ((flags & C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA) != 0 && size > 4) {
                length = Math.min(size - 4, ByteBuffer.wrap(data, from, 4).getInt());
                from += 4;
            }
            if (length > 0 && crypto == null) decoder.put(timeUs, data, from, length);
            at = Math.max(at, timeUs);
            System.arraycopy(data, end - offset, data, 0, offset);
            end = offset;
        }

        /** What comes out of the decoder */
        private void pcm(long timeUs, double squares, int samples, long lastsUs) {
            // Nothing in between: that's silence as well
            if (until >= 0 && timeUs > until + SECOND_US / 4) wave.silence(Wave.spot(until, lengthUs), Wave.spot(timeUs, lengthUs));
            if (timeUs < lengthUs) wave.add(Wave.spot(timeUs, lengthUs), squares, samples);
            until = Math.max(until, timeUs + lastsUs);
        }
    }

    // ---- And what it sounds like

    private interface Heard {
        void pcm(long timeUs, double squares, int samples, long lastsUs);
    }

    private abstract static class Decoder {
        /** So many at once belong to the same spot, whatever comes out in one go */
        private static final int FRAMES = 256;
        private final Heard to;
        private short[] some = new short[0];

        Decoder(Heard to) {
            this.to = to;
        }

        /** The phone's own, or else the player's. Null: there's none */
        @Nullable
        static Decoder open(Format f, Heard to) {
            if (MimeTypes.AUDIO_RAW.equals(f.sampleMimeType)) return new None(f, to);
            try {
                return new Phones(f, to);
            } catch (IOException | RuntimeException e) {
                // It says so for DTS and the like
            }
            String own = Soft.decoder(f.sampleMimeType);
            long d = own == null ? 0 : Soft.open(own, Soft.extra(f), 1, Math.max(0, f.channelCount), Math.max(0, f.sampleRate), false);
            return d == 0 ? null : new Own(d, to);
        }

        abstract void put(long timeUs, byte[] data, int from, int length);

        void pause() { }

        void finish() { }

        void close() { }

        final void pcm(long timeUs, ByteBuffer data, int encoding, int channels, int rate) {
            int each = Util.getByteDepth(encoding), frames = channels <= 0 || rate <= 0 ? 0 : data.remaining() / (each * channels);
            boolean usual = encoding == C.ENCODING_PCM_16BIT;
            ShortBuffer shorts = usual ? data.order(ByteOrder.nativeOrder()).asShortBuffer() : null;
            int from = data.position();
            for (int f = 0; f < frames; f += FRAMES) {
                int many = Math.min(FRAMES, frames - f) * channels;
                double sum = 0;
                if (usual) {
                    if (some.length < many) some = new short[many];
                    shorts.get(some, 0, many);
                    long all = 0;
                    for (int n = 0; n < many; n++) all += some[n] * some[n];
                    sum = all / (32768.0 * 32768.0);
                } else for (int n = 0; n < many; n++) {
                    double v = sample(data, from + (f * channels + n) * each, encoding);
                    sum += v * v;
                }
                to.pcm(timeUs + f * SECOND_US / rate, sum, many, (long) (many / channels) * SECOND_US / rate);
            }
        }

        private static double sample(ByteBuffer d, int at, int encoding) {
            switch (encoding) {
                case C.ENCODING_PCM_8BIT: return ((d.get(at) & 255) - 128) / 128.0;
                case C.ENCODING_PCM_16BIT_BIG_ENDIAN: return (short) ((d.get(at) & 255) << 8 | d.get(at + 1) & 255) / 32768.0;
                case C.ENCODING_PCM_24BIT: return (d.get(at + 2) << 8 | d.get(at + 1) & 255) / 32768.0;
                case C.ENCODING_PCM_24BIT_BIG_ENDIAN: return (d.get(at) << 8 | d.get(at + 1) & 255) / 32768.0;
                case C.ENCODING_PCM_32BIT: return (d.get(at + 3) << 8 | d.get(at + 2) & 255) / 32768.0;
                case C.ENCODING_PCM_32BIT_BIG_ENDIAN: return (d.get(at) << 8 | d.get(at + 1) & 255) / 32768.0;
                case C.ENCODING_PCM_FLOAT: return Math.max(-1, Math.min(1, d.order(ByteOrder.nativeOrder()).getFloat(at)));
                default: return 0;
            }
        }
    }

    /** It's in the file just like that */
    private static final class None extends Decoder {
        private final Format format;

        None(Format f, Heard to) {
            super(to);
            format = f;
        }

        @Override
        void put(long timeUs, byte[] data, int from, int length) {
            pcm(timeUs, ByteBuffer.wrap(data, from, length).slice(), format.pcmEncoding, format.channelCount, format.sampleRate);
        }
    }

    private static final class Own extends Decoder {
        private long decoder;
        private ByteBuffer in = ByteBuffer.allocateDirect(8192), out = ByteBuffer.allocateDirect(8192);

        Own(long decoder, Heard to) {
            super(to);
            this.decoder = decoder;
        }

        @Override
        void put(long timeUs, byte[] data, int from, int length) {
            if (in.capacity() < length) in = ByteBuffer.allocateDirect(length * 2);
            in.clear();
            in.put(data, from, length);
            int n = Soft.decode(decoder, in, 0, length, timeUs);
            // A damaged one isn't worth a word: this is only a picture
            if (n <= 0) return;
            if (out.capacity() < n) out = ByteBuffer.allocateDirect(n * 2);
            out.clear();
            out.limit(n);
            Soft.take(decoder, out);
            pcm(timeUs, out, C.ENCODING_PCM_16BIT, Soft.channels(decoder), Soft.rate(decoder));
        }

        @Override
        void pause() {
            Soft.flush(decoder);
        }

        @Override
        void close() {
            if (decoder != 0) Soft.close(decoder);
            decoder = 0;
        }
    }

    private static final class Phones extends Decoder {
        private static final int SOON_US = 5000, PATIENCE = 600, LAST = 20;
        private final MediaFormat format;
        private final String mime;
        private final MediaCodec.BufferInfo about = new MediaCodec.BufferInfo();
        private MediaCodec codec;
        private int channels, rate, encoding = C.ENCODING_PCM_16BIT;
        private boolean spoke, ended;

        Phones(Format f, Heard to) throws IOException {
            super(to);
            format = MediaFormatUtil.createMediaFormatFromFormat(f);
            mime = f.sampleMimeType;
            channels = Math.max(1, f.channelCount);
            rate = Math.max(1, f.sampleRate);
            start();
        }

        private void start() throws IOException {
            codec = MediaCodec.createDecoderByType(String.valueOf(mime));
            try {
                codec.configure(format, null, null, 0);
                codec.start();
            } catch (RuntimeException e) {
                codec.release();
                throw e;
            }
            spoke = false;
        }

        @Override
        void put(long timeUs, byte[] data, int from, int length) {
            for (int n = 0; ; n++) {
                int i = codec.dequeueInputBuffer(n == 0 ? 0 : SOON_US);
                if (i >= 0) {
                    ByteBuffer b = codec.getInputBuffer(i);
                    boolean fits = b != null && b.capacity() >= length;
                    if (fits) {
                        b.clear();
                        b.put(data, from, length);
                    }
                    codec.queueInputBuffer(i, 0, fits ? length : 0, timeUs, 0);
                    break;
                }
                take(SOON_US);
                if (n > PATIENCE) throw new IllegalStateException("The decoder for " + mime + " doesn't go on");
            }
            take(0);
        }

        /** False: there was nothing */
        private boolean take(long waitUs) {
            boolean some = false;
            for (int o; (o = codec.dequeueOutputBuffer(about, waitUs)) >= 0 || o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || o == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED; ) {
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    encoding = f.containsKey(MediaFormat.KEY_PCM_ENCODING) ? f.getInteger(MediaFormat.KEY_PCM_ENCODING) : C.ENCODING_PCM_16BIT;
                }
                if (o < 0) continue;
                some = spoke = true;
                ByteBuffer b = codec.getOutputBuffer(o);
                if (b != null && about.size > 0) {
                    b.limit(about.offset + about.size);
                    b.position(about.offset);
                    pcm(about.presentationTimeUs, b.slice(), encoding, channels, rate);
                }
                codec.releaseOutputBuffer(o, false);
                ended |= (about.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                if (ended) break;
            }
            return some;
        }

        @Override
        void pause() {
            while (take(2L * SOON_US)) Thread.yield();
            if (spoke) {
                codec.flush();
                return;
            }
            // Too early for that: it would forget what it was told in the beginning
            codec.release();
            try {
                start();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        void finish() {
            for (int n = 0; n < LAST && !ended; n++) {
                int i = codec.dequeueInputBuffer(SOON_US);
                if (i < 0) {
                    take(SOON_US);
                    continue;
                }
                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                for (int k = 0; k < LAST && !ended; k++) take(2L * SOON_US);
                return;
            }
        }

        @Override
        void close() {
            codec.release();
        }
    }
}
