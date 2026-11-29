package seoultech.se.tetris.infra.network;

/** Game mode configuration. Item mode and time-limit are independent options. */
public enum VersusMode {
    NORMAL(false, false), ITEM(true, false), TIMED(false, true), ITEM_TIMED(true, true);
    private final boolean item;
    private final boolean timed;
    VersusMode(boolean item, boolean timed) { this.item = item; this.timed = timed; }
    public boolean itemMode() { return item; }
    public boolean timeMode() { return timed; }
    public static VersusMode fromFlags(boolean item, boolean timed) {
        if (item && timed) return ITEM_TIMED;
        if (item) return ITEM;
        if (timed) return TIMED;
        return NORMAL;
    }
}
