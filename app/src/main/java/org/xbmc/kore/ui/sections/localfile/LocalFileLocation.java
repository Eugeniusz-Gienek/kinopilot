/*
 * Copyright 2015 DanhDroid. All rights reserved.
 * Copyright 2019 Upabjojr. All rights reserved.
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
package org.xbmc.kore.ui.sections.localfile;


import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;

import org.xbmc.kore.jsonrpc.type.PlaylistType;

/**
 * An entry of the Local Files list: a file or folder on the phone, reached through a folder the user added with the
 * system's folder picker, or one of the list's own entries (going up, the added folders, adding a folder, picking
 * files).
 */
public class LocalFileLocation implements Parcelable {
    /** A file or folder inside an added folder */
    public static final int DOCUMENT = 0;
    /** ".." */
    public static final int PARENT = 1;
    /** One of the folders the user added, on the top level */
    public static final int ADDED_FOLDER = 2;
    /** "Add folder" on the top level */
    public static final int ADD_FOLDER = 3;
    /** "Pick files" on the top level */
    public static final int PICK_FILES = 4;

    public final int kind;
    public final String fileName;
    public final String details;
    public final String sizeDuration;

    /**
     * content:// URI: of the document for {@link #DOCUMENT}, of the folder tree for {@link #ADDED_FOLDER}, null
     * otherwise
     */
    public final String fullPath;
    public final boolean isDirectory;
    public final String mimeType;

    public LocalFileLocation(int kind, String fileName, String uri, boolean isDir, String mimeType,
                             String details, String sizeDuration) {
        this.kind = kind;
        this.fileName = fileName;
        this.fullPath = uri;
        this.isDirectory = isDir;
        this.mimeType = mimeType;
        this.details = details;
        this.sizeDuration = sizeDuration;
    }

    private LocalFileLocation(Parcel in) {
        this.kind = in.readInt();
        this.fileName = in.readString();
        this.fullPath = in.readString();
        this.isDirectory = (in.readInt() != 0);
        this.mimeType = in.readString();
        this.details = in.readString();
        this.sizeDuration = in.readString();
    }

    public int describeContents() {
        return 0;
    }

    public void writeToParcel(Parcel out, int flags) {
        out.writeInt(kind);
        out.writeString(fileName);
        out.writeString(fullPath);
        out.writeInt(isDirectory ? 1 : 0);
        out.writeString(mimeType);
        out.writeString(details);
        out.writeString(sizeDuration);
    }

    public static final Creator<LocalFileLocation> CREATOR = new Creator<LocalFileLocation>() {
        public LocalFileLocation createFromParcel(Parcel in) {
            return new LocalFileLocation(in);
        }

        public LocalFileLocation[] newArray(int size) {
            return new LocalFileLocation[size];
        }
    };

    /** True for a file that can be played */
    public boolean isFile() {
        return kind == DOCUMENT && !isDirectory;
    }

    private static String getFileMimeType(final String filename) {
        if (!TextUtils.isEmpty(filename)) {
            int dotPos = filename.lastIndexOf('.');
            if (dotPos >= 0) {
                String extension = filename.substring(dotPos + 1).toLowerCase();
                return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
            }
        }
        return "";
    }

    /** The type the folder's app reported, or else the one that goes with the file name's extension */
    public String getMimeType() {
        if (!TextUtils.isEmpty(mimeType) && !"application/octet-stream".equals(mimeType)) return mimeType;
        return getFileMimeType(fileName);
    }

    public int getPlaylistTypeId() {
        String mimeType = getMimeType();
        if (TextUtils.isEmpty(mimeType)) {
            return -1;
        } else if (mimeType.matches("video.*")) {
            return PlaylistType.VIDEO_PLAYLISTID;
        } else if (mimeType.matches("audio.*")) {
            return PlaylistType.MUSIC_PLAYLISTID;
        } else if (mimeType.matches("image.*")) {
            return PlaylistType.PICTURE_PLAYLISTID;
        }
        return -1;
    }
}
