package org.xbmc.kore.ui.sections.localfile;


import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.provider.OpenableColumns;

import org.xbmc.kore.utils.LogUtils;

import java.io.FileNotFoundException;
import java.io.InputStream;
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

    private final Response forbidden = newFixedLengthResponse(Response.Status.FORBIDDEN, "", "");

    @Override
    public Response serve(IHTTPSession session) {

        Map<String, List<String>> params = session.getParameters();

        List<String> lstToken = params.get("token");
        if (lstToken == null ||
            lstToken.get(0) == null ||
            !lstToken.get(0).equals(this.token)) {
            return forbidden;
        }

        InputStream is;
        String mimeType;
        try {
            if (params.containsKey("uri")) {
                int uri_number = Integer.parseInt(params.get("uri").get(0));
                if (uri_number < 0 || uri_number >= localUriList.size()) return forbidden;
                Uri uri = localUriList.get(uri_number);

                try {
                    // ensure that we can read the URI's content, even if the component
                    // that originally provided this permission has died. Files in an added folder don't need it,
                    // the folder's own permission covers them
                    context.grantUriPermission(context.getPackageName(), uri,
                                               Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException e) {
                    LogUtils.LOGW(LogUtils.makeLogTag(HttpApp.class), e.toString());
                }

                is = context.getContentResolver().openInputStream(uri);
                mimeType = context.getContentResolver().getType(uri);
                if (is == null) return forbidden;
            } else {
                return forbidden;
            }
        } catch (FileNotFoundException | SecurityException | NumberFormatException e) {
            LogUtils.LOGW(LogUtils.makeLogTag(HttpApp.class), e.toString());
            return forbidden;
        }

        return newChunkedResponse(Response.Status.OK, mimeType, is);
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
