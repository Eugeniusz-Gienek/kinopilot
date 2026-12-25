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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.Decoder;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.VideoDecoderOutputBuffer;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.PriorityQueue;
import java.util.concurrent.Executor;

/**
 * Packets in, pictures out, on a thread of its own. FFmpeg works on several pictures at once, so they come out later
 * than their packets went in, and the last ones only when it's told that there's nothing more.
 */
@OptIn(markerClass = UnstableApi.class)
final class SoftPictures implements Decoder<DecoderInputBuffer, VideoDecoderOutputBuffer, Soft.Failed> {
    private static final int PACKETS = 8, PICTURES = 4;
    /** That many packets in a row with nothing but errors: there's no use */
    private static final int ENOUGH_ERRORS = 60;
    static final int NO_HURRY = 0, HURRY = 1, UNSEEN = 2;

    static final class Picture extends VideoDecoderOutputBuffer {
        long frame;

        Picture(Owner<VideoDecoderOutputBuffer> owner) {
            super(owner);
        }
    }

    private final String name;
    private final float pixelShape;
    private final boolean aside;
    private final Thread thread;

    private final Object lock = new Object();
    // All of these belong to the lock
    private final ArrayDeque<DecoderInputBuffer> freePackets = new ArrayDeque<>(), packets = new ArrayDeque<>();
    private final ArrayDeque<Picture> freePictures = new ArrayDeque<>(), pictures = new ArrayDeque<>();
    private final Picture[] allPictures = new Picture[PICTURES];
    @Nullable private DecoderInputBuffer given;
    @Nullable private Soft.Failed failed;
    @Nullable private Callback callback;
    @Nullable private Executor executor;
    private boolean flushing, released;
    private int skipped;
    private long startUs = C.TIME_UNSET;

    private volatile boolean hurry;

    // Only for the thread
    private final long decoder;
    private final long[] about = new long[6];
    private final PriorityQueue<Long> times = new PriorityQueue<>();
    private boolean sorted;
    private long last = Long.MIN_VALUE;
    private int errors;
    private boolean saidPixels;

    SoftPictures(Format format, int threads) throws Soft.Failed {
        name = Soft.decoder(format.sampleMimeType);
        pixelShape = format.pixelWidthHeightRatio;
        aside = format.rotationDegrees % 180 != 0;
        decoder = name == null ? 0 : Soft.open(name, Soft.extra(format), threads, Math.max(0, format.width), Math.max(0, format.height), false);
        if (decoder == 0) throw new Soft.Failed("FFmpeg can't open its decoder for " + format.sampleMimeType);
        for (int n = 0; n < PACKETS; n++) {
            DecoderInputBuffer b = new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT);
            if (format.maxInputSize > 0) b.ensureSpaceForWrite(format.maxInputSize);
            freePackets.add(b);
        }
        for (int n = 0; n < PICTURES; n++) freePictures.add(allPictures[n] = new Picture(this::giveBack));
        thread = new Thread(this::work, "soft-pictures");
        thread.start();
    }

    @NonNull
    @Override
    public String getName() {
        return Soft.NAME + name;
    }

    /** Pictures come too late: leave out what's hardly visible (until told otherwise) */
    void hurry(boolean on) {
        hurry = on;
    }

    // ---- For the renderer

    @Override
    public void setOutputStartTimeUs(long us) {
        synchronized (lock) {
            startUs = us;
        }
    }

    @Override
    public void setCallback(@NonNull Callback callback, @NonNull Executor executor) {
        synchronized (lock) {
            this.callback = callback;
            this.executor = executor;
        }
    }

    @Nullable
    @Override
    public DecoderInputBuffer dequeueInputBuffer() throws Soft.Failed {
        synchronized (lock) {
            if (failed != null) throw failed;
            return given = flushing ? null : freePackets.poll();
        }
    }

    @Override
    public void queueInputBuffer(@NonNull DecoderInputBuffer packet) throws Soft.Failed {
        synchronized (lock) {
            if (failed != null) throw failed;
            packets.add(packet);
            given = null;
            lock.notifyAll();
        }
    }

    @Nullable
    @Override
    public VideoDecoderOutputBuffer dequeueOutputBuffer() throws Soft.Failed {
        synchronized (lock) {
            if (failed != null) throw failed;
            return flushing ? null : pictures.poll();
        }
    }

    @Override
    public void flush() {
        synchronized (lock) {
            flushing = true;
            if (given != null) free(given);
            given = null;
            while (!packets.isEmpty()) free(packets.poll());
            while (!pictures.isEmpty()) free(pictures.poll());
            lock.notifyAll();
        }
    }

    @Override
    public void release() {
        synchronized (lock) {
            released = true;
            lock.notifyAll();
        }
        boolean interrupted = false;
        while (true) {
            try {
                thread.join();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void giveBack(VideoDecoderOutputBuffer picture) {
        synchronized (lock) {
            free((Picture) picture);
            lock.notifyAll();
        }
    }

    // ---- With the lock

    private void free(DecoderInputBuffer packet) {
        packet.clear();
        freePackets.add(packet);
        if (callback != null && executor != null && !released) executor.execute(callback::onInputBufferAvailable);
    }

    private void free(Picture picture) {
        if (picture.frame != 0) Soft.forget(picture.frame);
        picture.frame = 0;
        picture.clear();
        if (!freePictures.contains(picture)) freePictures.add(picture);
    }

    private void out(Picture picture) {
        picture.skippedOutputBufferCount = skipped;
        skipped = 0;
        pictures.add(picture);
        if (callback != null && executor != null) executor.execute(callback::onOutputBufferAvailable);
    }

    // ---- The thread

    private void work() {
        try {
            while (true) {
                DecoderInputBuffer packet;
                long start;
                synchronized (lock) {
                    while (!released && !flushing && packets.isEmpty()) lock.wait();
                    if (released) break;
                    if (flushing) {
                        Soft.flush(decoder);
                        times.clear();
                        last = Long.MIN_VALUE;
                        skipped = 0;
                        flushing = false;
                        if (callback != null && executor != null) executor.execute(callback::onInputBufferAvailable);
                        continue;
                    }
                    packet = packets.poll();
                    start = startUs;
                }
                if (packet.isEndOfStream()) finish();
                else decode(packet, start);
                synchronized (lock) {
                    free(packet);
                }
            }
        } catch (InterruptedException e) {
            // Nobody does that
        } catch (Soft.Failed e) {
            synchronized (lock) {
                failed = e;
                if (callback != null && executor != null) executor.execute(callback::onOutputBufferAvailable);
            }
        } finally {
            synchronized (lock) {
                // The renderer may have kept one: its content goes, too, with the decoder
                while (!released) {
                    try {
                        lock.wait();
                    } catch (InterruptedException ignored) {
                        // Still not released
                    }
                }
                for (Picture p : allPictures) {
                    if (p.frame != 0) Soft.forget(p.frame);
                    p.frame = 0;
                }
            }
            Soft.close(decoder);
        }
    }

    private void decode(DecoderInputBuffer packet, long start) throws InterruptedException, Soft.Failed {
        ByteBuffer data = packet.data;
        if (data == null || !data.hasRemaining()) return;
        times.add(packet.timeUs);
        int how = !sorted && start != C.TIME_UNSET && packet.timeUs < start ? UNSEEN : hurry ? HURRY : NO_HURRY;
        while (true) {
            int answer = Soft.send(decoder, data, data.position(), data.remaining(), packet.timeUs, how);
            count(answer);
            if (!take() || answer != Soft.AGAIN) return;
        }
    }

    private void finish() throws InterruptedException, Soft.Failed {
        Soft.send(decoder, null, 0, 0, 0, NO_HURRY);
        if (!take()) return;
        Soft.flush(decoder);
        times.clear();
        last = Long.MIN_VALUE;
        Picture end = place();
        if (end == null) return;
        end.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
        synchronized (lock) {
            if (flushing) free(end);
            else out(end);
        }
    }

    /** One damaged packet isn't the end */
    private void count(int answer) throws Soft.Failed {
        if (answer >= 0) return;
        if (++errors > ENOUGH_ERRORS) throw new Soft.Failed("FFmpeg: " + Soft.error(answer));
    }

    /** Room for a picture, or null when stopped */
    @Nullable
    private Picture place() throws InterruptedException {
        synchronized (lock) {
            while (!released && !flushing && freePictures.isEmpty()) lock.wait();
            return released || flushing ? null : freePictures.poll();
        }
    }

    /** All the pictures that are ready. False: stopped in the middle, by a flush or the end of everything */
    private boolean take() throws InterruptedException, Soft.Failed {
        while (true) {
            Picture p = place();
            if (p == null) return false;
            int answer = Soft.receive(decoder, about);
            if (answer != Soft.DONE) {
                synchronized (lock) {
                    free(p);
                }
                count(answer);
                if (answer < 0) continue;
                return true;
            }
            errors = 0;
            if (!saidPixels) Now.INSTANCE.later(Soft.NAME + name + " makes " + Soft.pixels(about[0]));
            saidPixels = true;
            long time = time(about[1]);
            float shape = pixelShape > 0 && pixelShape != 1 ? pixelShape : about[4] > 0 && about[5] > 0 ? (float) about[4] / about[5] : 1;
            int width = Math.max(1, Math.round(about[2] * shape)), height = (int) about[3];
            synchronized (lock) {
                p.init(time, C.VIDEO_OUTPUT_MODE_SURFACE_YUV, null);
                p.frame = about[0];
                p.width = aside ? height : width;
                p.height = aside ? width : height;
                if (flushing) free(p);
                else if (startUs != C.TIME_UNSET && time < startUs) {
                    skipped++;
                    free(p);
                } else out(p);
            }
        }
    }

    /**
     * Some files (AVI) only say in which order pictures are decoded, not when they're to be seen. That shows when they
     * go back in time. They come out in the right order, though, so each one gets the earliest time that's left
     */
    private long time(long said) {
        if (!sorted && said > last) times.remove(said);
        else {
            sorted = true;
            while (!times.isEmpty() && times.peek() <= last) times.poll();
            said = times.isEmpty() ? last + 1 : times.poll();
        }
        return last = said;
    }
}
