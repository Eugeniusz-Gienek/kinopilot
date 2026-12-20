package org.xbmc.kore.ui.sections.localfile;


import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import org.xbmc.kore.utils.LogUtils;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.security.SecureRandom;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD;

import static android.content.Context.WIFI_SERVICE;


public class HttpApp extends NanoHTTPD {

    private HttpApp(Context context, int port) throws IOException {
        super(port);
        // Lives as long as the app, so not tied to the screen that started it
        this.context = context.getApplicationContext();
        this.localUriList = new LinkedList<>();
        this.token = generateToken();
        start(NanoHTTPD.SOCKET_READ_TIMEOUT, false);
    }

    private String generateToken() {
        StringBuilder token = new StringBuilder();

        SecureRandom sr = new SecureRandom();

        int TOKEN_LENGTH = 12;
        for (int i = 0; i < TOKEN_LENGTH; i++) {
            int n = sr.nextInt(26*2 + 10);
            if (n < 26) {
                n += 'A';
            } else if (n < 26*2) {
                n += 'a' - 26;
            } else {
                n += '0' - 26*2;
            }
            token.append((char) n);
        }

        return token.toString();
    }

    private final Context context;
    private final LinkedList<Uri> localUriList;
    private int currentIndex;
    private final String token;

    /** A new one for every request: a response is sent once, it can't be shared between requests */
    private static Response forbidden() {
        return newFixedLengthResponse(Response.Status.FORBIDDEN, NanoHTTPD.MIME_PLAINTEXT, "");
    }

    private static final String TAG = LogUtils.makeLogTag(HttpApp.class);

    @Override
    public Response serve(IHTTPSession session) {

        Map<String, List<String>> params = session.getParameters();

        List<String> lstToken = params.get("token");
        if (lstToken == null ||
            lstToken.get(0) == null ||
            !lstToken.get(0).equals(this.token)) {
            return forbidden();
        }

        Uri uri;
        try {
            List<String> number = params.get("uri");
            if (number == null || number.isEmpty()) return forbidden();
            int uri_number = Integer.parseInt(number.get(0));
            if (uri_number < 0 || uri_number >= localUriList.size()) return forbidden();
            uri = localUriList.get(uri_number);
        } catch (NumberFormatException e) {
            return forbidden();
        }

        try {
            // ensure that we can read the URI's content, even if the component
            // that originally provided this permission has died. Files in an added folder don't need it,
            // the folder's own permission covers them
            context.grantUriPermission(context.getPackageName(), uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            LogUtils.LOGW(TAG, e.toString());
        }

        ContentResolver resolver = context.getContentResolver();
        String mimeType;
        ParcelFileDescriptor pfd;
        try {
            mimeType = resolver.getType(uri);
            pfd = resolver.openFileDescriptor(uri, "r");
        } catch (FileNotFoundException | SecurityException | IllegalArgumentException e) {
            LogUtils.LOGW(TAG, "Can't open " + uri + ": " + e);
            return forbidden();
        }
        if (pfd == null) return forbidden();

        boolean head = Method.HEAD.equals(session.getMethod());
        long size = pfd.getStatSize();
        FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd);

        if (size < 0) {
            // Not a plain file (a pipe from another app, say): no size, no seeking, send it as it comes
            if (head) {
                closeQuietly(in);
                return newFixedLengthResponse(Response.Status.OK, mimeType, new ByteArrayInputStream(new byte[0]), 0);
            }
            return newChunkedResponse(Response.Status.OK, mimeType, in);
        }

        // The size and byte ranges let Kodi seek, and read files that keep their index at the end, like MP4s
        // recorded by phones. Without them Kodi gives up on those.
        long start = 0, end = size - 1;
        boolean partial = false;
        String range = session.getHeaders().get("range");
        if (range != null && range.startsWith("bytes=")) {
            String spec = range.substring("bytes=".length());
            int comma = spec.indexOf(',');
            if (comma >= 0) spec = spec.substring(0, comma);
            spec = spec.trim();
            int dash = spec.indexOf('-');
            try {
                if (dash > 0) {
                    start = Long.parseLong(spec.substring(0, dash).trim());
                    String last = spec.substring(dash + 1).trim();
                    if (!last.isEmpty()) end = Math.min(Long.parseLong(last), size - 1);
                    partial = true;
                } else if (dash == 0) {
                    start = Math.max(0, size - Long.parseLong(spec.substring(1).trim()));
                    partial = true;
                }
            } catch (NumberFormatException e) {
                // A range we can't read: send the whole file
                start = 0;
                end = size - 1;
                partial = false;
            }
            if (partial && (start >= size || start > end)) {
                closeQuietly(in);
                Response r = newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, mimeType,
                                                    new ByteArrayInputStream(new byte[0]), 0);
                r.addHeader("Content-Range", "bytes */" + size);
                return r;
            }
        }

        long length = end - start + 1;
        Response.Status status = partial ? Response.Status.PARTIAL_CONTENT : Response.Status.OK;
        Response r;
        if (head) {
            // Headers only, with the length the body would have
            closeQuietly(in);
            r = newFixedLengthResponse(status, mimeType, new ByteArrayInputStream(new byte[0]), length);
        } else {
            if (start > 0) {
                try {
                    in.getChannel().position(start);
                } catch (IOException e) {
                    LogUtils.LOGW(TAG, "Can't seek in " + uri + ": " + e);
                    closeQuietly(in);
                    return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, mimeType,
                                                  new ByteArrayInputStream(new byte[0]), 0);
                }
            }
            r = newFixedLengthResponse(status, mimeType, in, length);
        }
        r.addHeader("Accept-Ranges", "bytes");
        if (partial) r.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + size);
        return r;
    }

    private static void closeQuietly(Closeable c) {
        try {
            c.close();
        } catch (IOException ignored) {
        }
    }

    public void addUri(Uri uri) {
        // Keep access to it for when Kodi gets to it, maybe much later from a queue. Access given to a screen
        // (a picked or shared file) can end with that screen.
        try {
            context.grantUriPermission(context.getPackageName(), uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            LogUtils.LOGW(LogUtils.makeLogTag(HttpApp.class), e.toString());
        }
        if (localUriList.contains(uri)) {
            currentIndex = localUriList.indexOf(uri);
        } else {
            this.localUriList.add(uri);
            currentIndex = localUriList.size() - 1;
        }
    }

    private String getIpAddress() throws UnknownHostException {
        WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(WIFI_SERVICE);
        byte[] byte_address = BigInteger.valueOf(wm.getConnectionInfo().getIpAddress()).toByteArray();
        // Reverse `byte_address`:
        for (int i = 0; i < byte_address.length/2; i++) {
            byte temp = byte_address[i];
            int j = byte_address.length - i - 1;
            if (j < 0)
                break;
            byte_address[i] = byte_address[j];
            byte_address[j] = temp;
        }
        InetAddress inet_address = InetAddress.getByAddress(byte_address);
        return inet_address.getHostAddress();
    }

    public String getLinkToFile() {
        String ip;
        try {
            ip = getIpAddress();
        } catch (UnknownHostException uhe) {
            return null;
        }
        try {
            if (!isAlive())
                start();
        } catch (IOException ioe) {
            LogUtils.LOGE(LogUtils.makeLogTag(HttpApp.class), ioe.getMessage());
        }
        String filename = getFileNameFromUri(localUriList.get(currentIndex));
        String path = Uri.encode(filename) + "?uri=" + currentIndex;
        return "http://" + ip + ":" + getListeningPort() + "/" + path + "&token=" + token;
    }

    private String getFileNameFromUri(Uri contentUri) {
        String fileName = "";
        // Let's parse the Uri to detect the filename:
        if (contentUri.toString().startsWith("content://")) {
            Cursor cursor = null;
            try {
                cursor = context.getContentResolver().query(contentUri, null, null, null, null);
                if (cursor != null && cursor.moveToFirst()) {
                    // Unrolled to prevent error on lint
                    int colIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (colIdx >= 0)
                        fileName = cursor.getString(colIdx);
                }
            } finally {
                if (cursor != null)
                    cursor.close();
            }
        }

        return fileName;
    }

    private static HttpApp http_app = null;

    public static HttpApp getInstance(Context context, int port) throws IOException {
        if (http_app == null) {
            synchronized (HttpApp.class) {
                if (http_app == null) {
                    http_app = new HttpApp(context, port);
                }
            }
        }
        return http_app;
    }

}
