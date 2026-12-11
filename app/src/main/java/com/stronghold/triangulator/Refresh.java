package com.stronghold.triangulator;

import android.view.Display;
import android.view.WindowManager;

/** Asks for the display's fastest refresh rate so the app and the floating window are as smooth as the screen allows. */
final class Refresh {

    private Refresh() {}

    /** Sets the window's preferred mode to the highest refresh rate at the current resolution. */
    static void max(Display display, WindowManager.LayoutParams lp) {
        try {
            Display.Mode cur = display.getMode();
            Display.Mode best = null;
            for (Display.Mode m : display.getSupportedModes()) {
                if (m.getPhysicalWidth() != cur.getPhysicalWidth() || m.getPhysicalHeight() != cur.getPhysicalHeight()) continue;
                if (best == null || m.getRefreshRate() > best.getRefreshRate()) best = m;
            }
            if (best != null) {
                lp.preferredDisplayModeId = best.getModeId();
                lp.preferredRefreshRate = best.getRefreshRate();
            }
        } catch (Exception ignored) {
            // the system keeps its own choice
        }
    }
}
