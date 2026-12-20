package gov.census.cspro.maps;

import android.app.Activity;
import android.content.Intent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The Google Maps screens CSEntry has always used.
 */
public class DefaultMapScreenLauncher implements MapScreenLauncher
{
    @NonNull @Override
    public Intent showMapIntent(@NonNull Activity currentActivity)
    {
        return new Intent(currentActivity, MapsActivity.class);
    }

    @NonNull @Override
    public Intent capturePolygonIntent(@NonNull Activity currentActivity)
    {
        return new Intent(currentActivity, CapturePolygonActivity.class);
    }

    @Nullable @Override
    public Intent addFlowIntent(@NonNull Activity currentActivity)
    {
        return null;
    }

    @Override
    public boolean hasFramesMenu()
    {
        return false;
    }

    @Override
    public void editFrames(@NonNull Activity currentActivity)
    {
    }

    @Override
    public boolean hasRecordsMap()
    {
        return false;
    }

    @Override
    public void viewRecordsOnMap(@NonNull Activity currentActivity, @NonNull java.util.List<gov.census.cspro.data.CaseSummary> cases, @Nullable gov.census.cspro.data.CaseSummary focus)
    {
    }

    @Override
    public void casesListed(@NonNull Activity currentActivity, @NonNull java.util.List<gov.census.cspro.data.CaseSummary> cases)
    {
    }
}
