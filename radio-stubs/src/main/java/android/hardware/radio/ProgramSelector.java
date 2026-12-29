package android.hardware.radio;

/** Stub von AOSP r48 — siehe radio-stubs/build.gradle. */
public final class ProgramSelector {

    public static final int IDENTIFIER_TYPE_AMFM_FREQUENCY = 1;
    public static final int IDENTIFIER_TYPE_RDS_PI = 2;

    private final Identifier mPrimaryId;
    private final Identifier[] mSecondaryIds;

    public ProgramSelector(Identifier primaryId, Identifier[] secondaryIds) {
        mPrimaryId = primaryId;
        mSecondaryIds = secondaryIds == null ? new Identifier[0] : secondaryIds;
    }

    public static ProgramSelector createAmFmSelector(int band, int frequencyKhz) {
        return new ProgramSelector(
                new Identifier(IDENTIFIER_TYPE_AMFM_FREQUENCY, frequencyKhz), new Identifier[0]);
    }

    public Identifier getPrimaryId() {
        return mPrimaryId;
    }

    public Identifier[] getSecondaryIds() {
        return mSecondaryIds;
    }

    public Identifier[] getAllIds(int type) {
        int n = (mPrimaryId != null && mPrimaryId.getType() == type) ? 1 : 0;
        for (Identifier id : mSecondaryIds) {
            if (id.getType() == type) n++;
        }
        Identifier[] out = new Identifier[n];
        int i = 0;
        if (mPrimaryId != null && mPrimaryId.getType() == type) out[i++] = mPrimaryId;
        for (Identifier id : mSecondaryIds) {
            if (id.getType() == type) out[i++] = id;
        }
        return out;
    }

    public static final class Identifier {
        private final int mType;
        private final long mValue;

        public Identifier(int type, long value) {
            mType = type;
            mValue = value;
        }

        public int getType() {
            return mType;
        }

        public long getValue() {
            return mValue;
        }
    }
}
