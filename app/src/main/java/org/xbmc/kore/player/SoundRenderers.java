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

import android.content.Context;
import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;

import java.util.ArrayList;

/** Sound decoded by the phone, and by the player's own decoders where the phone has none (DTS, say) */
@OptIn(markerClass = UnstableApi.class)
public class SoundRenderers extends DefaultRenderersFactory {
    public SoundRenderers(Context context) {
        super(context);
    }

    @Override
    protected void buildAudioRenderers(@NonNull Context context, int mode, @NonNull MediaCodecSelector selector, boolean fallback,
                                       @NonNull AudioSink sink, @NonNull Handler handler, @NonNull AudioRendererEventListener listener,
                                       @NonNull ArrayList<Renderer> out) {
        super.buildAudioRenderers(context, mode, selector, fallback, sink, handler, listener, out);
        // The first one that can do it gets it
        if (Soft.THERE) out.add(new SoftSound(handler, listener, sink));
    }
}
