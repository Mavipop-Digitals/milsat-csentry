package gov.census.cspro.maps;

import android.app.Activity;
import android.content.Intent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Chooses the screens used to show a map and to capture a polygon. The map flavor of the build
 * supplies the implementation through {@link MapScreenLauncherProvider}.
 */
public interface MapScreenLauncher
{
    @NonNull Intent showMapIntent(@NonNull Activity currentActivity);

    @NonNull Intent capturePolygonIntent(@NonNull Activity currentActivity);

    /** A screen to run before a new case is started, or null when adding a case goes straight to the form. */
    @Nullable Intent addFlowIntent(@NonNull Activity currentActivity);
    /** Whether the case list menu has a Frames entry. */
    boolean hasFramesMenu();
    /** Runs when the Frames entry of the case list menu is chosen. */
    void editFrames(@NonNull Activity currentActivity);
}
