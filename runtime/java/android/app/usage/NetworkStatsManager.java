package android.app.usage;
/** Queries historical network usage (API 23). Mac.apk keeps none, so queries
 *  return an empty NetworkStats. */
public class NetworkStatsManager {
    public NetworkStatsManager() {}

    /** Told when the traffic of a network passes a threshold: never, as none is counted. */
    public abstract static class UsageCallback {
        private boolean registered;
        public UsageCallback() {}
        public abstract void onThresholdReached(int networkType, String subscriberId);
    }

    public void registerUsageCallback(int networkType, String subscriberId, long thresholdBytes, UsageCallback callback) {
        registerUsageCallback(networkType, subscriberId, thresholdBytes, callback, null);
    }
    public void registerUsageCallback(int networkType, String subscriberId, long thresholdBytes, UsageCallback callback,
            android.os.Handler handler) {
        java.util.Objects.requireNonNull(callback, "UsageCallback cannot be null");
        callback.registered = true;
    }
    public void unregisterUsageCallback(UsageCallback callback) {
        if (callback == null || !callback.registered) throw new IllegalArgumentException("Invalid UsageCallback");
    }
    public NetworkStats queryDetailsForUidTagState(int networkType, String subscriberId, long startTime, long endTime, int uid, int tag, int state) { return new NetworkStats(); }
    public NetworkStats querySummary(int networkType, String subscriberId, long startTime, long endTime) { return new NetworkStats(); }
    public NetworkStats queryDetails(int networkType, String subscriberId, long startTime, long endTime) { return new NetworkStats(); }
    public NetworkStats queryDetailsForUid(int networkType, String subscriberId, long startTime, long endTime, int uid) { return new NetworkStats(); }
    public NetworkStats queryDetailsForUidTag(int networkType, String subscriberId, long startTime, long endTime, int uid, int tag) { return new NetworkStats(); }
    public NetworkStats.Bucket querySummaryForDevice(int networkType, String subscriberId, long startTime, long endTime) { return new NetworkStats.Bucket(); }
    public NetworkStats.Bucket querySummaryForUser(int networkType, String subscriberId, long startTime, long endTime) { return new NetworkStats.Bucket(); }
}
