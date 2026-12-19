package gov.census.cspro.maps;

/**
 * An activity showing a map that can save what the map shows to an image file.
 */
public interface MapSnapshotter
{
    /**
     * Saves the map to a PNG or JPEG file and then completes the running engine function with the
     * error message, or null when it worked.
     */
    void saveSnapshot(String imagePath);
}
