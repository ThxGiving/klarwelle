package android.hardware.radio;

import java.util.List;

/** Stub von AOSP r48 — siehe radio-stubs/build.gradle. */
public final class ProgramList implements AutoCloseable {

    public void registerListCallback(ListCallback callback) {
    }

    public void addOnCompleteListener(OnCompleteListener listener) {
    }

    public List<RadioManager.ProgramInfo> toList() {
        return java.util.Collections.emptyList();
    }

    @Override
    public void close() {
    }

    public static abstract class ListCallback {
        public void onItemChanged(ProgramSelector.Identifier id) {}

        public void onItemRemoved(ProgramSelector.Identifier id) {}
    }

    public interface OnCompleteListener {
        void onComplete();
    }

    /** Wir filtern nicht; die Liste kommt vollständig. */
    public static final class Filter {
    }
}
