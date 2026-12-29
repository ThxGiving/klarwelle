package android.hardware.radio;

import java.util.HashMap;
import java.util.Map;

/** Stub von AOSP r48 — siehe radio-stubs/build.gradle. */
public final class RadioMetadata {

    public static final String METADATA_KEY_RDS_PS = "android.hardware.radio.metadata.RDS_PS";
    public static final String METADATA_KEY_RDS_PTY = "android.hardware.radio.metadata.RDS_PTY";
    public static final String METADATA_KEY_RDS_RT = "android.hardware.radio.metadata.RDS_RT";

    private final Map<String, Object> mValues = new HashMap<>();

    /** Nur für Tests: im Framework entsteht das Objekt über einen Builder. */
    public RadioMetadata put(String key, Object value) {
        mValues.put(key, value);
        return this;
    }

    public String getString(String key) {
        Object v = mValues.get(key);
        return v instanceof String ? (String) v : null;
    }

    public int getInt(String key) {
        Object v = mValues.get(key);
        return v instanceof Integer ? (Integer) v : 0;
    }
}
