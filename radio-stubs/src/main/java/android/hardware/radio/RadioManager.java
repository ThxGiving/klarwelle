package android.hardware.radio;

import android.os.Handler;

import java.util.List;

/** Stub von AOSP r48 — siehe radio-stubs/build.gradle. */
public class RadioManager {

    public static final int STATUS_OK = 0;
    public static final int STATUS_ERROR = Integer.MIN_VALUE;
    public static final int STATUS_PERMISSION_DENIED = -1;

    public static final int BAND_INVALID = -1;
    public static final int BAND_AM = 0;
    public static final int BAND_FM = 1;

    public int listModules(List<ModuleProperties> modules) {
        return STATUS_ERROR;
    }

    public RadioTuner openTuner(int moduleId, BandConfig config, boolean withAudio,
            RadioTuner.Callback callback, Handler handler) {
        return null;
    }

    public static class ModuleProperties {
        public int getId() {
            return 0;
        }

        public String getServiceName() {
            return "";
        }
    }

    /** Wir übergeben immer null; der Tuner nimmt dann seine eigene Vorgabe. */
    public static class BandConfig {
    }

    public static class ProgramInfo {

        private final ProgramSelector mSelector;
        private final ProgramSelector.Identifier mLogicallyTunedTo;
        private final ProgramSelector.Identifier mPhysicallyTunedTo;
        private final boolean mStereo;
        private final boolean mTrafficAnnouncement;
        private final int mSignalQuality;
        private final RadioMetadata mMetadata;

        /** Nur für Tests: im Framework kommt das Objekt aus der HAL. */
        public ProgramInfo(ProgramSelector selector,
                ProgramSelector.Identifier logicallyTunedTo,
                ProgramSelector.Identifier physicallyTunedTo,
                boolean stereo, boolean trafficAnnouncement, int signalQuality,
                RadioMetadata metadata) {
            mSelector = selector;
            mLogicallyTunedTo = logicallyTunedTo;
            mPhysicallyTunedTo = physicallyTunedTo;
            mStereo = stereo;
            mTrafficAnnouncement = trafficAnnouncement;
            mSignalQuality = signalQuality;
            mMetadata = metadata;
        }

        public ProgramSelector getSelector() {
            return mSelector;
        }

        public ProgramSelector.Identifier getLogicallyTunedTo() {
            return mLogicallyTunedTo;
        }

        public ProgramSelector.Identifier getPhysicallyTunedTo() {
            return mPhysicallyTunedTo;
        }

        public boolean isStereo() {
            return mStereo;
        }

        public boolean isTrafficAnnouncementActive() {
            return mTrafficAnnouncement;
        }

        public int getSignalStrength() {
            return mSignalQuality;
        }

        public RadioMetadata getMetadata() {
            return mMetadata;
        }
    }
}
