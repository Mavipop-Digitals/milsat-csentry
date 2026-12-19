package gov.census.cspro.maps;

import android.app.Activity;
import android.content.Intent;
import androidx.annotation.NonNull;

public class MapScreenLauncherProvider
{
    private static final MapScreenLauncher ourLauncher = new MapScreenLauncher()
    {
        @NonNull @Override
        public Intent showMapIntent(@NonNull Activity currentActivity)
        {
            return new Intent(currentActivity, MilsatMapActivity.class);
        }

        @NonNull @Override
        public Intent capturePolygonIntent(@NonNull Activity currentActivity)
        {
            return new Intent(currentActivity, MilsatCapturePolygonActivity.class);
        }
    };

    public static @NonNull MapScreenLauncher get()
    {
        return ourLauncher;
    }
}
