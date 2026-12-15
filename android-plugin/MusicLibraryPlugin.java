package com.dhun.player;

import android.Manifest;
import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

/**
 * Finds the music saved on the phone (MediaStore) and hands the list to the web page.
 * Android 13 and newer ask for "Music and audio"; older versions ask for "Storage".
 */
@CapacitorPlugin(
    name = "MusicLibrary",
    permissions = {
        @Permission(alias = "audio", strings = { Manifest.permission.READ_MEDIA_AUDIO }),
        @Permission(alias = "storage", strings = { Manifest.permission.READ_EXTERNAL_STORAGE }),
        @Permission(alias = "notif", strings = { "android.permission.POST_NOTIFICATIONS" })
    }
)
public class MusicLibraryPlugin extends Plugin {

    private static MusicLibraryPlugin instance;

    @Override
    public void load() { instance = this; }

    /** Buttons of the notification (prev / play / next) are passed on to the web page. */
    static void sendAction(String action) {
        if (instance != null) {
            JSObject o = new JSObject();
            o.put("action", action);
            instance.notifyListeners("media", o);
        }
    }

    @PluginMethod
    public void setPlayback(PluginCall call) {
        Integer pos = call.getInt("pos", 0), dur = call.getInt("dur", 0);
        PlayService.useCard = !Boolean.FALSE.equals(call.getBoolean("card", true));
        PlayService.show(getContext().getApplicationContext(), call.getString("title", "Dhun"), call.getBoolean("playing", true), pos == null ? 0 : pos, dur == null ? 0 : dur);
        JSObject r = new JSObject();
        r.put("enabled", PlayService.enabled(getContext().getApplicationContext()));
        call.resolve(r);
    }

    private android.content.BroadcastReceiver screenRx;

    /** Lets the page show a visualizer over the lock screen while music plays. */
    @PluginMethod
    public void setLockScreen(PluginCall call) {
        final boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        final android.app.Activity a = getActivity();
        if (a == null) { call.resolve(); return; }
        a.runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    if (Build.VERSION.SDK_INT >= 27) {
                        a.setShowWhenLocked(on);
                    } else if (on) {
                        a.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
                    } else {
                        a.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
                    }
                } catch (Exception e) { }
                if (on && screenRx == null) {
                    screenRx = new android.content.BroadcastReceiver() {
                        @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                            String act = i.getAction();
                            JSObject o = new JSObject();
                            if (android.content.Intent.ACTION_SCREEN_OFF.equals(act)) { o.put("locked", true); notifyListeners("screen", o); }
                            else if (android.content.Intent.ACTION_USER_PRESENT.equals(act)) { o.put("locked", false); notifyListeners("screen", o); }
                        }
                    };
                    android.content.IntentFilter f = new android.content.IntentFilter();
                    f.addAction(android.content.Intent.ACTION_SCREEN_OFF);
                    f.addAction(android.content.Intent.ACTION_USER_PRESENT);
                    getContext().registerReceiver(screenRx, f);
                } else if (!on && screenRx != null) {
                    try { getContext().unregisterReceiver(screenRx); } catch (Exception e) { }
                    screenRx = null;
                }
            }
        });
        call.resolve();
    }

    /** Reports what the system actually shows for Dhun, so a missing notification can be explained. */
    @PluginMethod
    public void diag(PluginCall call) {
        android.content.Context c = getContext().getApplicationContext();
        JSObject o = new JSObject();
        o.put("enabled", PlayService.enabled(c));
        o.put("running", PlayService.running);
        o.put("err", PlayService.lastErr);
        o.put("shown", PlayService.shown);
        o.put("sdk", Build.VERSION.SDK_INT);
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            StringBuilder sb = new StringBuilder();
            if (Build.VERSION.SDK_INT >= 23) {
                for (android.service.notification.StatusBarNotification n : nm.getActiveNotifications()) {
                    sb.append(n.getId());
                    if (Build.VERSION.SDK_INT >= 26) sb.append("/").append(n.getNotification().getChannelId());
                    sb.append(" ");
                }
            }
            o.put("active", sb.toString());
            StringBuilder cb = new StringBuilder();
            if (Build.VERSION.SDK_INT >= 26) {
                for (android.app.NotificationChannel ch : nm.getNotificationChannels()) {
                    cb.append(ch.getId()).append("=").append(ch.getImportance()).append(" ");
                }
            }
            o.put("channels", cb.toString());
        } catch (Throwable e) {
            o.put("active", "error " + e);
        }
        call.resolve(o);
    }

    @PluginMethod
    public void stopPlayback(PluginCall call) {
        PlayService.hide(getContext().getApplicationContext());
        call.resolve();
    }

    @PluginMethod
    public void askNotify(PluginCall call) {
        if (Build.VERSION.SDK_INT < 33 || getPermissionState("notif") == PermissionState.GRANTED) { call.resolve(); return; }
        requestPermissionForAlias("notif", call, "notifResult");
    }

    @PermissionCallback
    private void notifResult(PluginCall call) { call.resolve(); }

    private String permissionAlias() {
        return Build.VERSION.SDK_INT >= 33 ? "audio" : "storage";
    }

    @PluginMethod
    public void scan(PluginCall call) {
        if (getPermissionState(permissionAlias()) != PermissionState.GRANTED) {
            requestPermissionForAlias(permissionAlias(), call, "permissionResult");
            return;
        }
        doScan(call);
    }

    @PermissionCallback
    private void permissionResult(PluginCall call) {
        if (getPermissionState(permissionAlias()) == PermissionState.GRANTED) {
            doScan(call);
        } else {
            call.reject("permission");
        }
    }

    /** Opens the phone's share sheet with the song card picture (PNG sent from the page as base64). */
    @PluginMethod
    public void shareImage(PluginCall call) {
        String b64 = call.getString("base64");
        String text = call.getString("text", "");
        if (b64 == null) {
            call.reject("no image");
            return;
        }
        try {
            byte[] bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            java.io.File dir = new java.io.File(getContext().getCacheDir(), "share");
            dir.mkdirs();
            java.io.File file = new java.io.File(dir, "dhun-card.png");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                out.write(bytes);
            }
            Uri uri = androidx.core.content.FileProvider.getUriForFile(
                getContext(), getContext().getPackageName() + ".fileprovider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("image/png");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_TEXT, text);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, "Share karo");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(chooser);
            call.resolve();
        } catch (Exception e) {
            call.reject("share failed: " + e.getMessage());
        }
    }

    private void doScan(final PluginCall call) {
        new Thread(() -> {
            JSArray songs = new JSArray();
            Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            String[] projection = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION
            };
            // real music only: skips ringtones, alarms and clips shorter than 30 seconds
            String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0 AND " + MediaStore.Audio.Media.DURATION + " >= 30000";
            try (Cursor c = getContext().getContentResolver().query(collection, projection, selection, null, null)) {
                if (c != null) {
                    int iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                    int iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                    int iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
                    int iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                    while (c.moveToNext()) {
                        JSObject o = new JSObject();
                        o.put("uri", ContentUris.withAppendedId(collection, c.getLong(iId)).toString());
                        o.put("title", c.getString(iTitle));
                        o.put("artist", c.getString(iArtist));
                        o.put("duration", c.getLong(iDur) / 1000.0);
                        songs.put(o);
                    }
                }
            } catch (Exception e) {
                call.reject("scan failed: " + e.getMessage());
                return;
            }
            JSObject result = new JSObject();
            result.put("songs", songs);
            call.resolve(result);
        }).start();
    }
}
