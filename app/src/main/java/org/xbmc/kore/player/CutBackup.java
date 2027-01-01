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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Videos' beginnings and ends that somebody has set by hand, in the file with the app's settings */
public final class CutBackup {
    private static final String CUTS = "beginningsAndEnds", VIDEOS = "videos", BANDS = "bands";

    private CutBackup() { }

    public static void export(Context context, ObjectNode root) {
        ObjectNode all = root.putObject(CUTS);
        CutStore.export(context, all.putArray(VIDEOS), all.putArray(BANDS));
    }

    public static void apply(Context context, JsonNode root) {
        CutStore.add(context, root.path(CUTS).path(VIDEOS), root.path(CUTS).path(BANDS));
    }
}
