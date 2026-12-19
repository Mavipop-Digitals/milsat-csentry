package gov.census.cspro.maps;

import androidx.annotation.NonNull;

public class MapScreenLauncherProvider
{
    private static final MapScreenLauncher ourLauncher = new DefaultMapScreenLauncher();

    public static @NonNull MapScreenLauncher get()
    {
        return ourLauncher;
    }
}
