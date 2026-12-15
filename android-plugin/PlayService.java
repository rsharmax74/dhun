package com.dhun.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps Dhun alive while a song plays with the screen off or another app open,
 * and shows the usual music card (icon buttons and a seek bar) in the notification
 * shade and on the lock screen.
 */
public class PlayService extends Service {
    static final String CHANNEL = "dhun_play";
    static final int ID = 4107;
    static final int CARD_ID = 4108;
    static final String CARD_CHANNEL = "dhun_card";
    static final String CMD = "com.dhun.player.CMD";
    static volatile boolean running = false;
    static volatile String lastErr = "";
    static volatile boolean useCard = true;
    static volatile boolean lastWant = true;
    static volatile String shown = "";

    private static MediaSession session;
    private static String curTitle = "Dhun";
    private static boolean curPlaying = true;
    private static long curPos = 0, curDur = 0;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        if (in != null && CMD.equals(in.getAction())) {
            String c = in.getStringExtra("cmd");
            if (c != null) MusicLibraryPlugin.sendAction(c);
            if (!running) { stopSelf(); }
            return START_NOT_STICKY;
        }
        Notification n = current(this);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(ID, n);
            }
            running = true;
            try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(CARD_ID); } catch (Exception e) { }
        } catch (Throwable e) {
            lastErr += " startForeground:" + e;
            running = false;
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        releaseSession();
        super.onDestroy();
    }

    private static PendingIntent cmd(Context c, String name, int req) {
        Intent i = new Intent(c, PlayService.class).setAction(CMD).putExtra("cmd", name);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getService(c, req, i, fl);
    }

    private static synchronized MediaSession session(Context c) {
        if (session == null) {
            session = new MediaSession(c.getApplicationContext(), "Dhun");
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { MusicLibraryPlugin.sendAction("play"); }
                @Override public void onPause() { MusicLibraryPlugin.sendAction("pause"); }
                @Override public void onSkipToNext() { MusicLibraryPlugin.sendAction("next"); }
                @Override public void onSkipToPrevious() { MusicLibraryPlugin.sendAction("prev"); }
                @Override public void onSeekTo(long pos) { MusicLibraryPlugin.sendAction("seek:" + pos); }
            });
            session.setActive(true);
        }
        return session;
    }

    private static synchronized void releaseSession() {
        if (session != null) {
            try { session.setActive(false); session.release(); } catch (Exception e) { }
            session = null;
        }
    }

    private static void updateSession(Context c) {
        MediaSession s = session(c);
        s.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, curTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Dhun")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, curDur > 0 ? curDur : -1)
            .build());
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO;
        s.setPlaybackState(new PlaybackState.Builder()
            .setActions(actions)
            .setState(curPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, curPos, curPlaying ? 1f : 0f)
            .build());
    }

    private static Notification.Action act(Context c, int icon, String label, String name, int req) {
        return new Notification.Action.Builder(Icon.createWithResource("android", icon), label, cmd(c, name, req)).build();
    }

    /** The always-visible notification that keeps the service alive (same plain style that worked before). */
    static Notification simple(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Dhun chal rahi hai", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        androidx.core.app.NotificationCompat.Builder b = new androidx.core.app.NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(curTitle)
            .setContentText("Dhun")
            .setContentIntent(PendingIntent.getActivity(c, 0, open, fl))
            .setOngoing(curPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Pichla", cmd(c, "prev", 1))
            .addAction(curPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, curPlaying ? "Roko" : "Chalao", cmd(c, "play", 2))
            .addAction(android.R.drawable.ic_media_next, "Agla", cmd(c, "next", 3));
        try { Bitmap art = BitmapFactory.decodeResource(c.getResources(), R.mipmap.ic_launcher); if (art != null) b.setLargeIcon(art); } catch (Throwable e) { }
        return b.build();
    }

    /** Barest possible notification, used only if the normal one cannot be built. */
    static Notification minimal(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Dhun chal rahi hai", NotificationManager.IMPORTANCE_LOW));
        }
        return new androidx.core.app.NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(curTitle).setContentText("Dhun").setOngoing(true).build();
    }

    /** The one notification Dhun shows: the icon card if it can be built, else the plain text one. */
    static Notification current(Context c) {
        if (useCard) {
            try { Notification n = buildCard(c); shown = "card"; return n; }
            catch (Throwable e) { lastErr += " card:" + e; }
        }
        shown = "simple";
        try { return simple(c); } catch (Throwable e) { lastErr += " simple:" + e; return minimal(c); }
    }

    /** The music card with icon buttons and a seek bar (shown by the system as a media player). */
    static void postCard(Context c) {
        try {
            ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(CARD_ID, buildCard(c));
        } catch (Throwable e) { lastErr += " card:" + e; }
    }

    static Notification buildCard(Context c) {
        updateSession(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Dhun chal rahi hai", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(curTitle)
            .setContentText("Dhun")
            .setContentIntent(PendingIntent.getActivity(c, 0, open, fl))
            .setOngoing(curPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(act(c, android.R.drawable.ic_media_previous, "Pichla", "prev", 1))
            .addAction(act(c, curPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, curPlaying ? "Roko" : "Chalao", "play", 2))
            .addAction(act(c, android.R.drawable.ic_media_next, "Agla", "next", 3))
            .setStyle(new Notification.MediaStyle().setMediaSession(session(c).getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        try {
            Bitmap art = BitmapFactory.decodeResource(c.getResources(), R.mipmap.ic_launcher);
            if (art != null) b.setLargeIcon(art);
        } catch (Exception e) { }
        return b.build();
    }

    /** Called from the plugin: starts the service the first time, afterwards only refreshes the card. */
    static void show(Context c, String title, boolean playing, long pos, long dur) {
        curTitle = title; curPlaying = playing; curPos = pos; curDur = dur;
        try {
            boolean want = useCard;
            if (running && want == lastWant) {
                ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(ID, current(c));
                return;
            }
            lastWant = want;
            Intent i = new Intent(c, PlayService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Throwable e) {
            lastErr += " start:" + e;
        }
    }

    static boolean enabled(Context c) {
        try { return androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled(); } catch (Exception e) { return true; }
    }

    static void hide(Context c) {
        try { ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(CARD_ID); } catch (Exception e) { }
        try { c.stopService(new Intent(c, PlayService.class)); } catch (Exception e) { }
        running = false;
        releaseSession();
    }
}
