package jp.automation.javaskill;

/** Mutable, per-report byte budget; never shared across verification requests. */
public final class EvidenceReadBudget {
    private final long limit;
    private long consumed;

    public EvidenceReadBudget(long limit) {
        if (limit <= 0) throw new IllegalArgumentException("nonpositive evidence read budget");
        this.limit = limit;
    }

    public long remaining() { return limit - consumed; }
    public long consumed() { return consumed; }

    /** Charge every byte returned by a read, including bytes from failed checks. */
    public void recordRead(long count) {
        if (count < 0 || count > remaining()) throw new IllegalArgumentException("evidence read budget exceeded");
        consumed += count;
    }
}
