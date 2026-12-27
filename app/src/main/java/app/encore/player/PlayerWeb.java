package app.encore.player;

import android.content.Context;
import android.view.View;
import android.webkit.WebView;

/** A page that keeps running while a song plays, even with the screen off. */
final class PlayerWeb extends WebView {
    private boolean hold;

    PlayerWeb(Context c) { super(c); }

    void hold(boolean on) {
        if (hold == on) return;
        hold = on;
        if (on) {
            onResume();
            super.onWindowVisibilityChanged(View.VISIBLE);
        } else if (getWindowVisibility() != View.VISIBLE) {
            super.onWindowVisibilityChanged(getWindowVisibility());
        }
    }

    @Override protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(hold ? View.VISIBLE : v);
    }
}
