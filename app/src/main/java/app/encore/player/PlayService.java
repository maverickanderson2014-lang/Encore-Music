package app.encore.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Lock-screen and headphone controls, and the promise to Android that music is playing. */
public final class PlayService extends Service {
    private static final String CHANNEL = "playing", ACTION = "do";
    private static final long IDLE_MS = 10 * 60 * 1000;
    private static PlayService me;
    private static Now now = new Now();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private MediaSession session;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private String artUrl = "";
    private Bitmap art;

    private final Runnable idle = this::finish;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { MainActivity.send("pause", 0); }
    };

    /** Called with every change the page reports. */
    static void update(Context c, Now n) {
        now = n;
        if (me != null) { me.show(); return; }
        if (!n.playing) return;
        try { c.startForegroundService(new Intent(c, PlayService.class)); }
        catch (IllegalStateException e) { /* Android says no while the app is hidden; the song still plays */ }
    }

    static void stop() { if (me != null) me.finish(); }

    @Override public void onCreate() {
        super.onCreate();
        me = this;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Playing now", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);

        session = new MediaSession(this, "Encore");
        session.setSessionActivity(open());
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { MainActivity.send("play", 0); }
            @Override public void onPause() { MainActivity.send("pause", 0); }
            @Override public void onStop() { MainActivity.send("pause", 0); }
            @Override public void onSkipToNext() { MainActivity.send("next", 0); }
            @Override public void onSkipToPrevious() { MainActivity.send("prev", 0); }
            @Override public void onSeekTo(long p) { MainActivity.send("seek", p); }
        });
        session.setActive(true);

        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "encore:play");
        wake.setReferenceCounted(false);
        wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE))
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "encore:play");
        wifi.setReferenceCounted(false);
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getStringExtra(ACTION);
        if (a != null) MainActivity.send(a, 0);
        show();
        return START_NOT_STICKY;
    }

    private void show() {
        Now n = now;
        ui.removeCallbacks(idle);
        if (n.playing) { wake.acquire(6 * 60 * 60 * 1000L); wifi.acquire(); }
        else {
            if (wake.isHeld()) wake.release();
            if (wifi.isHeld()) wifi.release();
            ui.postDelayed(idle, IDLE_MS);
        }
        if (!n.art.equals(artUrl)) { artUrl = n.art; art = null; fetch(n.art); }

        MediaMetadata.Builder m = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, n.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, n.album);
        if (n.dur > 0) m.putLong(MediaMetadata.METADATA_KEY_DURATION, n.dur);
        if (art != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
        session.setMetadata(m.build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP)
                .setState(n.playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, n.pos, n.playing ? 1 : 0, n.at)
                .build());
        startForeground(1, card(n));
    }

    private String title() { return now.title.isEmpty() ? "Amazon Music" : now.title; }

    private Notification card(Now n) {
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_note)
                .setContentTitle(title())
                .setContentText(n.artist)
                .setContentIntent(open())
                .setOngoing(n.playing)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(button(R.drawable.ic_prev, "Previous", "prev"))
                .addAction(n.playing ? button(R.drawable.ic_pause, "Pause", "pause") : button(R.drawable.ic_play, "Play", "play"))
                .addAction(button(R.drawable.ic_next, "Next", "next"))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        if (art != null) b.setLargeIcon(art);
        return b.build();
    }

    private PendingIntent open() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action button(int icon, String label, String what) {
        PendingIntent p = PendingIntent.getService(this, what.hashCode(),
                new Intent(this, PlayService.class).putExtra(ACTION, what),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), label, p).build();
    }

    /** Album covers only, and only from Amazon's own picture servers. */
    private void fetch(String url) {
        Uri u = Uri.parse(url);
        String h = u.getHost();
        if (h == null || !"https".equals(u.getScheme())
                || !(h.endsWith(".media-amazon.com") || h.endsWith(".ssl-images-amazon.com"))) return;
        new Thread(() -> {
            Bitmap got = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                try (InputStream in = c.getInputStream()) { got = BitmapFactory.decodeStream(in); }
                finally { c.disconnect(); }
            } catch (Exception e) { /* no cover, the title still shows */ }
            if (got == null) return;
            int side = Math.max(got.getWidth(), got.getHeight());
            Bitmap pic = side <= 600 ? got
                    : Bitmap.createScaledBitmap(got, got.getWidth() * 600 / side, got.getHeight() * 600 / side, true);
            ui.post(() -> { if (me == this && url.equals(artUrl)) { art = pic; show(); } });
        }).start();
    }

    private void finish() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        MainActivity.rest();
    }

    @Override public void onTaskRemoved(Intent i) { MainActivity.send("pause", 0); finish(); }

    @Override public void onDestroy() {
        me = null;
        ui.removeCallbacks(idle);
        unregisterReceiver(unplugged);
        session.release();
        if (wake.isHeld()) wake.release();
        if (wifi.isHeld()) wifi.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
