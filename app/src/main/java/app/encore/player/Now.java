package app.encore.player;

import android.os.SystemClock;
import org.json.JSONObject;

/** What the page says is playing right now. */
final class Now {
    String title = "", artist = "", album = "", art = "";
    boolean playing;
    long pos, dur, at;

    static Now from(JSONObject o) {
        Now n = new Now();
        n.title = o.optString("title");
        n.artist = o.optString("artist");
        n.album = o.optString("album");
        n.art = o.optString("art");
        n.playing = o.optBoolean("playing");
        n.pos = o.optLong("pos");
        n.dur = o.optLong("dur");
        n.at = SystemClock.elapsedRealtime();
        return n;
    }
}
