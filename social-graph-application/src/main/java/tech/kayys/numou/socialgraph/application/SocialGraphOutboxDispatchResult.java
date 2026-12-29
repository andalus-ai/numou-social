package tech.kayys.numou.socialgraph.application;

/** Counts outcomes from one sequential dispatch pass. */
public record SocialGraphOutboxDispatchResult(int claimed, int published, int deferredOrDeadLettered, int leaseLost) {
    public SocialGraphOutboxDispatchResult {
        if (claimed < 0 || published < 0 || deferredOrDeadLettered < 0 || leaseLost < 0
                || published + deferredOrDeadLettered + leaseLost != claimed) {
            throw new IllegalArgumentException("Dispatch outcome counts must be non-negative and sum to claimed");
        }
    }
}
