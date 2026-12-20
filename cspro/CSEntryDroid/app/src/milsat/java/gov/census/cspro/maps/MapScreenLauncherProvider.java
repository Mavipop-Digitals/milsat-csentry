package gov.census.cspro.maps;

import android.app.Activity;
import android.content.Intent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import gov.census.cspro.engine.EngineInterface;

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

        @Nullable @Override
        public Intent addFlowIntent(@NonNull Activity currentActivity)
        {
            return new Intent(currentActivity, MilsatAddFlowActivity.class);
        }

        @Override
        public boolean hasFramesMenu()
        {
            return true;
        }

        @Override
        public void editFrames(@NonNull Activity currentActivity)
        {
            MilsatFramesDialog.INSTANCE.show(currentActivity, EngineInterface.getInstance().getApplicationDirectory(), null, true, () -> kotlin.Unit.INSTANCE, ids -> kotlin.Unit.INSTANCE);
        }
    };

    public static @NonNull MapScreenLauncher get()
    {
        return ourLauncher;
    }
}
