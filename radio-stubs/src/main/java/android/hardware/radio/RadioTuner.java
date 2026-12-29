package android.hardware.radio;

import java.util.Map;

/** Stub von AOSP r48 — siehe radio-stubs/build.gradle. */
public abstract class RadioTuner {

    public static final int DIRECTION_UP = 0;
    public static final int DIRECTION_DOWN = 1;

    public abstract void close();

    public abstract int setMute(boolean mute);

    public abstract int step(int direction, boolean skipSubChannel);

    public abstract int scan(int direction, boolean skipSubChannel);

    public abstract void tune(ProgramSelector selector);

    public abstract int cancel();

    public abstract boolean hasControl();

    public abstract ProgramList getDynamicProgramList(ProgramList.Filter filter);

    public abstract Map<String, String> setParameters(Map<String, String> parameters);

    public abstract Map<String, String> getParameters(java.util.List<String> keys);

    /**
     * Abstrakte **Klasse**, nicht Schnittstelle — genau deshalb reicht Reflection für diesen Weg
     * nicht aus und es braucht dieses Stub-Modul.
     */
    public static abstract class Callback {
        public void onError(int status) {}

        public void onTuneFailed(int result, ProgramSelector selector) {}

        public void onProgramInfoChanged(RadioManager.ProgramInfo info) {}

        public void onMetadataChanged(RadioMetadata metadata) {}

        public void onTrafficAnnouncement(boolean active) {}

        public void onControlChanged(boolean control) {}

        public void onProgramListChanged() {}

        public void onParametersUpdated(Map<String, String> parameters) {}
    }
}
