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
package org.xbmc.kore.phoneaudio;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTimestamp;
import android.media.AudioTrack;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Plays the decoded chunks, each at its time: the server time it was recorded at, plus the delay, in our clock.
 * The track runs all the time (silence when there's nothing); before each chunk it checks when its first frame
 * would be heard, and pads silence (early) or skips frames (late); small differences are evened out a frame here
 * and there, which can't be heard.
 * <p>
 * Some outputs are slower than the delay allows (Bluetooth adds 150 to 300 ms of its own): every chunk would be
 * late, and skipping can't catch up with that. Then the delay grows by itself, just enough, instead.
 */
final class Player {
    /** Further off than this: silence or a skip right away */
    static final long JUMP_NS = 40_000_000L;
    /** Closer than this (smoothed): fine as it is */
    static final long FINE_NS = 3_000_000L;
    /** What's added on top when the output turns out slower: a little room */
    private static final long MARGIN_NS = 40_000_000L;
    /** Late beyond catching up this many chunks in a row: the output is slower, not a hiccup */
    private static final int LATE_RUN = 3;
    private static final int SMOOTH = 8;

    private static final class Chunk {
        final long serverUs;
        final byte[] pcm;

        Chunk(long serverUs, byte[] pcm) {
            this.serverUs = serverUs;
            this.pcm = pcm;
        }
    }

    private final AudioTrack track;
    private final int rate, frameBytes;
    private final TimeSync time;
    private final LinkedBlockingQueue<Chunk> queue = new LinkedBlockingQueue<>(500);
    private final AudioTimestamp timestamp = new AudioTimestamp();
    private final Thread thread;
    private volatile boolean running = true;
    private volatile long delayUs;
    /** Added by itself for a slow output (see above) */
    private long extraUs;
    private long framesWritten;
    private int lateRun;
    /** The last few lateness values: the timestamps of some outputs (Bluetooth) jitter */
    private final long[] recent = new long[SMOOTH];
    private int recentCount, recentNext;

    Player(AudioFormatInfo format, TimeSync time, long delayUs) {
        this.rate = format.rate;
        this.frameBytes = 2 * format.channels;
        this.time = time;
        this.delayUs = delayUs;
        int channelMask = format.channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int min = AudioTrack.getMinBufferSize(rate, channelMask, AudioFormat.ENCODING_PCM_16BIT);
        // A small buffer: what's written is heard soon, so the timing stays close
        int size = Math.max(min, rate * frameBytes * 60 / 1000);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                                            .setUsage(AudioAttributes.USAGE_MEDIA)
                                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                            .build())
                .setAudioFormat(new AudioFormat.Builder()
                                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                        .setSampleRate(rate)
                                        .setChannelMask(channelMask)
                                        .build())
                .setBufferSizeInBytes(size)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        track.play();
        thread = new Thread(this::run, "phone-audio-player");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    void setDelayUs(long delayUs) {
        this.delayUs = delayUs;
    }

    void setVolume(int percent, boolean muted) {
        try {
            track.setVolume(muted ? 0f : Math.max(0, Math.min(100, percent)) / 100f);
        } catch (IllegalStateException ignored) {
        }
    }

    void enqueue(long serverUs, byte[] pcm) {
        // Full (it stopped playing): the oldest goes
        while (!queue.offer(new Chunk(serverUs, pcm))) queue.poll();
    }

    void release() {
        running = false;
        thread.interrupt();
        try {
            thread.join(500);
        } catch (InterruptedException ignored) {
        }
        try {
            track.pause();
            track.flush();
        } catch (IllegalStateException ignored) {
        }
        track.release();
    }

    private void run() {
        while (running) {
            Chunk c;
            try {
                c = queue.poll(10, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                return;
            }
            if (c == null || !time.isValid()) {
                writeSilence(rate / 100);
                continue;
            }
            int frames = c.pcm.length / frameBytes;
            long desiredNs = time.serverToLocalUs(c.serverUs + delayUs + extraUs) * 1000L;
            long lateNs = heardAtNs(framesWritten) - desiredNs;
            // Later than skipping can make up (only what waits in the track can be skipped): the output is slower
            if (lateNs > JUMP_NS && lateNs > bufferedNs() - 10_000_000L) {
                if (++lateRun < LATE_RUN) {
                    // Maybe a hiccup: played as it is, nothing dropped
                    write(c.pcm, 0, c.pcm.length);
                    continue;
                }
                extraUs += (lateNs + MARGIN_NS) / 1000;
                PhoneAudio.setOutputExtraMs((int) (extraUs / 1000));
                lateRun = 0;
                recentCount = 0;
                lateNs = -MARGIN_NS;
            } else {
                lateRun = 0;
            }
            long lateFrames = lateNs * rate / 1_000_000_000L;
            int from = 0;
            byte[] pcm = c.pcm;
            if (Math.abs(lateNs) > JUMP_NS) {
                recentCount = 0;
                if (lateNs < 0) {
                    writeSilence((int) Math.min(-lateFrames, rate));
                } else {
                    if (lateFrames >= frames) continue;
                    from = (int) lateFrames;
                }
            } else {
                long smooth = smoothed(lateNs);
                if (Math.abs(smooth) > FINE_NS) pcm = evenOut(c.pcm, frames, smooth * rate / 1_000_000_000L);
            }
            write(pcm, from * frameBytes, pcm.length - from * frameBytes);
        }
    }

    /**
     * Drops (late) or repeats (early) a few frames spread over the chunk, at most 1% of it, to close a small gap
     * without a sound
     */
    private byte[] evenOut(byte[] pcm, int frames, long lateFrames) {
        int n = (int) Math.min(Math.abs(lateFrames), Math.max(1, frames / 100));
        // Too short to spread it over: as it is, the next chunk does it
        if (frames < 4 * (n + 1)) return pcm;
        boolean drop = lateFrames > 0;
        int outFrames = drop ? frames - n : frames + n;
        byte[] out = new byte[outFrames * frameBytes];
        int step = Math.max(1, frames / (n + 1));
        int o = 0, done = 0;
        for (int f = 0; f < frames; f++) {
            boolean mark = done < n && f > 0 && f % step == 0;
            if (mark && drop) {
                done++;
                continue;
            }
            if (o >= outFrames) break;
            System.arraycopy(pcm, f * frameBytes, out, o * frameBytes, frameBytes);
            o++;
            if (mark && o < outFrames) {
                System.arraycopy(pcm, f * frameBytes, out, o * frameBytes, frameBytes);
                o++;
                done++;
            }
        }
        if (o < outFrames) {
            // Fewer marks than planned (a very short chunk): the rest is the last frame again
            for (; o < outFrames; o++) {
                System.arraycopy(pcm, (frames - 1) * frameBytes, out, o * frameBytes, frameBytes);
            }
        }
        return out;
    }

    /** The middle of the last few lateness values */
    private long smoothed(long lateNs) {
        recent[recentNext] = lateNs;
        recentNext = (recentNext + 1) % SMOOTH;
        if (recentCount < SMOOTH) recentCount++;
        long[] sorted = java.util.Arrays.copyOf(recent, recentCount);
        java.util.Arrays.sort(sorted);
        return sorted[recentCount / 2];
    }

    /** How long what's written but not yet taken from the track lasts: what skipping can make up at most */
    private long bufferedNs() {
        try {
            long head = track.getPlaybackHeadPosition() & 0xffffffffL;
            return Math.max(0, framesWritten - head) * 1_000_000_000L / rate;
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    /** When the frame with that number (counting all written) will be heard, in System.nanoTime() */
    private long heardAtNs(long frame) {
        try {
            long now = System.nanoTime();
            // A timestamp from long ago (the track ran dry meanwhile) says nothing about now
            if (track.getTimestamp(timestamp) && timestamp.framePosition > 0 &&
                now - timestamp.nanoTime < 1_000_000_000L) {
                return timestamp.nanoTime + (frame - timestamp.framePosition) * 1_000_000_000L / rate;
            }
            long head = track.getPlaybackHeadPosition() & 0xffffffffL;
            return System.nanoTime() + (frame - head) * 1_000_000_000L / rate;
        } catch (IllegalStateException e) {
            return System.nanoTime();
        }
    }

    private void writeSilence(int frames) {
        if (frames <= 0) return;
        write(new byte[frames * frameBytes], 0, frames * frameBytes);
    }

    private void write(byte[] data, int offset, int length) {
        if (length <= 0) return;
        int written = track.write(data, offset, length, AudioTrack.WRITE_BLOCKING);
        if (written > 0) framesWritten += written / frameBytes;
    }
}
