package gov.census.cspro.maps;

import android.app.Activity;
import android.content.Intent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import gov.census.cspro.data.CaseSummary;
import gov.census.cspro.engine.EngineInterface;
import java.util.ArrayList;
import java.util.List;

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

        @Override
        public boolean hasRecordsMap()
        {
            return true;
        }

        @Override
        public void viewRecordsOnMap(@NonNull Activity currentActivity, @NonNull List<CaseSummary> cases, @Nullable CaseSummary focus)
        {
            Intent intent = new Intent(currentActivity, MilsatRecordsActivity.class);
            MilsatRecordsActivity.setCases(caseRefs(cases));
            if (focus != null) intent.putExtra(MilsatRecordsActivity.EXTRA_FOCUS, focus.getKey());
            currentActivity.startActivity(intent);
        }

        @Override
        public void casesListed(@NonNull Activity currentActivity, @NonNull List<CaseSummary> cases)
        {
            if (!MilsatAddConfig.Companion.load(EngineInterface.getInstance().getApplicationDirectory()).getCaseIdIsRecordNumber()) return;
            List<String> keys = new ArrayList<>();
            for (CaseSummary item : cases) keys.add(item.getKey());
            MilsatRecords.INSTANCE.syncWithCases(currentActivity, EngineInterface.getInstance().getApplicationDirectory(), keys);
            MilsatArcGis.INSTANCE.send(currentActivity, EngineInterface.getInstance().getApplicationDirectory(), keys);
        }

        private List<MilsatRecords.CaseRef> caseRefs(List<CaseSummary> cases)
        {
            List<MilsatRecords.CaseRef> refs = new ArrayList<>();
            for (CaseSummary item : cases) refs.add(new MilsatRecords.CaseRef(item.getKey(), item.getCaseLabel(), item.getLatitude(), item.getLongitude()));
            return refs;
        }
    };

    public static @NonNull MapScreenLauncher get()
    {
        return ourLauncher;
    }
}
