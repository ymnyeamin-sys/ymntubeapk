package org.schabi.newpipe.fragments.detail;

import android.content.pm.ActivityInfo;
import android.view.View;

final class FullscreenLayoutPolicy {
    private FullscreenLayoutPolicy() {
    }

    static int chromeVisibility(final boolean fullscreen, final int originalVisibility) {
        return fullscreen ? View.GONE : originalVisibility;
    }

    static int playerBottomMargin(final boolean fullscreen, final int originalBottomMargin) {
        return fullscreen ? 0 : originalBottomMargin;
    }

    static int requestedOrientation(final boolean fullscreen,
                                   final int originalOrientation) {
        if (fullscreen) {
            return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        }
        // The orientation captured on entering fullscreen can already be a landscape one when
        // the fragment was recreated while fullscreen. Restoring it would leave the app stuck in
        // landscape after leaving fullscreen, so fall back to the app's portrait default.
        return isLandscape(originalOrientation)
                ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT : originalOrientation;
    }

    private static boolean isLandscape(final int orientation) {
        return orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                || orientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                || orientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                || orientation == ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE;
    }
}
