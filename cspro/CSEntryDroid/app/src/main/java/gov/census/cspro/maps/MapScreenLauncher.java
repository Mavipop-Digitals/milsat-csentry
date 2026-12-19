package gov.census.cspro.maps;

import android.app.Activity;
import android.content.Intent;
import androidx.annotation.NonNull;

/**
 * Chooses the screens used to show a map and to capture a polygon. The map flavor of the build
 * supplies the implementation through {@link MapScreenLauncherProvider}.
 */
public interface MapScreenLauncher
{
    @NonNull Intent showMapIntent(@NonNull Activity currentActivity);

    @NonNull Intent capturePolygonIntent(@NonNull Activity currentActivity);
}
