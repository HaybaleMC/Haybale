package io.haybale.haybale.compat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Thread-safe registry tracking plugin compatibility classifications and bounded runtime failure telemetry.
 * Safe for concurrent reads and writes from region tick threads, the global tick thread, and async threads.
 */
@NullMarked
public final class HaybaleCompatibilityRegistry {

    public enum FailureCategory {
        THREAD_VIOLATION,
        SCHEDULER_UNSUPPORTED,
        UNSUPPORTED_API,
        EVENT_FAILURE,
        OTHER
    }

    public enum BridgeType {
        LEGACY_ASYNC_SCHEDULER,
        LEGACY_SYNC_SCHEDULER,
        LEGACY_TELEPORT_ASYNC,
        GLOBAL_WORLD_TIME_WEATHER,
        GLOBAL_WORLD_SETTINGS,
        GLOBAL_CONSOLE_COMMAND,
        ENTITY_COMMAND_DISPATCH,
        ENTITY_STATE_BRIDGE,
        OFF_REGION_TPS_FALLBACK
    }

    public record FailureSample(
        Instant timestamp,
        FailureCategory category,
        String threadName,
        String message
    ) {
    }

    public static final class PluginRecord {
        private final String normalizedName;
        private final String name;
        private final String displayName;
        private final String version;
        private final boolean declaredFoliaSupported;
        private final PluginCompatibilityStatus status;
        private final String decisionReason;
        private final boolean allowedToLoad;

        private final AtomicLong totalFailures = new AtomicLong();
        private final AtomicLong threadViolations = new AtomicLong();
        private final AtomicLong schedulerErrors = new AtomicLong();
        private final AtomicLong unsupportedApiErrors = new AtomicLong();
        private final AtomicLong eventFailures = new AtomicLong();
        private final EnumMap<BridgeType, LongAdder> bridgeHits = createBridgeHitCounters();

        private final ConcurrentLinkedDeque<FailureSample> recentSamples = new ConcurrentLinkedDeque<>();
        private final AtomicInteger sampleCount = new AtomicInteger();

        private PluginRecord(
            final String name,
            final String displayName,
            final String version,
            final boolean declaredFoliaSupported,
            final PluginCompatibilityDecision decision
        ) {
            this.normalizedName = HaybaleCompatibilityConfig.normalizePluginName(name);
            this.name = name;
            this.displayName = displayName;
            this.version = version;
            this.declaredFoliaSupported = declaredFoliaSupported;
            this.status = decision.status();
            this.decisionReason = decision.reason();
            this.allowedToLoad = decision.allowed();
        }

        public String normalizedName() {
            return this.normalizedName;
        }

        public String name() {
            return this.name;
        }

        public String displayName() {
            return this.displayName;
        }

        public String version() {
            return this.version;
        }

        public boolean declaredFoliaSupported() {
            return this.declaredFoliaSupported;
        }

        public PluginCompatibilityStatus status() {
            return this.status;
        }

        public String decisionReason() {
            return this.decisionReason;
        }

        public boolean allowedToLoad() {
            return this.allowedToLoad;
        }

        public long totalFailures() {
            return this.totalFailures.get();
        }

        public long threadViolations() {
            return this.threadViolations.get();
        }

        public long schedulerErrors() {
            return this.schedulerErrors.get();
        }

        public long unsupportedApiErrors() {
            return this.unsupportedApiErrors.get();
        }

        public long eventFailures() {
            return this.eventFailures.get();
        }

        public long bridgeHits(final BridgeType type) {
            return this.bridgeHits.get(Objects.requireNonNull(type, "type")).sum();
        }

        public long totalBridgeHits() {
            long total = 0L;
            for (final LongAdder adder : this.bridgeHits.values()) {
                total += adder.sum();
            }
            return total;
        }

        public long legacyAsyncTasks() {
            return this.bridgeHits(BridgeType.LEGACY_ASYNC_SCHEDULER);
        }

        public long legacySyncTasks() {
            return this.bridgeHits(BridgeType.LEGACY_SYNC_SCHEDULER);
        }

        void recordBridgeHit(final BridgeType type) {
            this.bridgeHits.get(Objects.requireNonNull(type, "type")).increment();
        }

        public List<FailureSample> recentSamples() {
            return List.copyOf(this.recentSamples);
        }

        void recordFailure(final FailureCategory category, final String threadName, final String message, final int maxSamples) {
            this.totalFailures.incrementAndGet();
            switch (category) {
                case THREAD_VIOLATION -> this.threadViolations.incrementAndGet();
                case SCHEDULER_UNSUPPORTED -> this.schedulerErrors.incrementAndGet();
                case UNSUPPORTED_API -> this.unsupportedApiErrors.incrementAndGet();
                case EVENT_FAILURE -> this.eventFailures.incrementAndGet();
                case OTHER -> { }
            }

            if (maxSamples <= 0) {
                return;
            }
            this.recentSamples.addLast(new FailureSample(Instant.now(), category, threadName, message));
            if (this.sampleCount.incrementAndGet() > maxSamples) {
                if (this.recentSamples.pollFirst() != null) {
                    this.sampleCount.decrementAndGet();
                }
            }
        }

        long resetFailures() {
            final long cleared = this.totalFailures.getAndSet(0L);
            this.threadViolations.set(0L);
            this.schedulerErrors.set(0L);
            this.unsupportedApiErrors.set(0L);
            this.eventFailures.set(0L);
            this.recentSamples.clear();
            this.sampleCount.set(0);
            return cleared;
        }
    }

    private final ConcurrentHashMap<String, PluginRecord> records = new ConcurrentHashMap<>();
    private final AtomicLong unattributedThreadViolations = new AtomicLong();
    private final AtomicLong unattributedUnsupportedApiErrors = new AtomicLong();
    private final EnumMap<BridgeType, LongAdder> bridgeHits = createBridgeHitCounters();

    private static EnumMap<BridgeType, LongAdder> createBridgeHitCounters() {
        final EnumMap<BridgeType, LongAdder> map = new EnumMap<>(BridgeType.class);
        for (final BridgeType type : BridgeType.values()) {
            map.put(type, new LongAdder());
        }
        return map;
    }

    public void recordBridgeHit(final BridgeType type) {
        this.bridgeHits.get(Objects.requireNonNull(type, "type")).increment();
    }

    public void recordBridgeHit(final BridgeType type, final @Nullable String pluginName) {
        Objects.requireNonNull(type, "type");
        this.bridgeHits.get(type).increment();
        if (pluginName == null || pluginName.isBlank()) {
            return;
        }
        final PluginRecord record = this.records.get(HaybaleCompatibilityConfig.normalizePluginName(pluginName));
        if (record != null) {
            record.recordBridgeHit(type);
        }
    }

    public void recordPluginLegacyTask(final String pluginName, final boolean sync) {
        this.recordBridgeHit(sync ? BridgeType.LEGACY_SYNC_SCHEDULER : BridgeType.LEGACY_ASYNC_SCHEDULER, pluginName);
    }

    public long bridgeHits(final BridgeType type) {
        return this.bridgeHits.get(Objects.requireNonNull(type, "type")).sum();
    }

    public long totalBridgeHits() {
        long total = 0L;
        for (final LongAdder adder : this.bridgeHits.values()) {
            total += adder.sum();
        }
        return total;
    }

    public void resetBridgeHits() {
        for (final LongAdder adder : this.bridgeHits.values()) {
            adder.reset();
        }
    }

    public PluginRecord recordEvaluation(
        final String name,
        final String displayName,
        final String version,
        final boolean declaredFoliaSupported,
        final PluginCompatibilityDecision decision
    ) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(decision, "decision");

        final PluginRecord record = new PluginRecord(name, displayName, version, declaredFoliaSupported, decision);
        this.records.put(record.normalizedName(), record);
        return record;
    }

    public void recordRuntimeFailure(
        final String pluginName,
        final FailureCategory category,
        final @Nullable String message,
        final HaybaleCompatibilityConfig config
    ) {
        if (!config.recordRuntimeFailures()) {
            return;
        }
        final PluginRecord record = this.records.get(HaybaleCompatibilityConfig.normalizePluginName(pluginName));
        if (record == null) {
            return;
        }
        record.recordFailure(
            category,
            Thread.currentThread().getName(),
            message != null ? message : "(no message)",
            config.maxFailureSamplesPerPlugin()
        );
    }

    public Optional<PluginRecord> getRecord(final String pluginName) {
        return Optional.ofNullable(this.records.get(HaybaleCompatibilityConfig.normalizePluginName(pluginName)));
    }

    public Collection<PluginRecord> getAllRecords() {
        final List<PluginRecord> copy = new ArrayList<>(this.records.values());
        copy.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return Collections.unmodifiableList(copy);
    }

    public void recordUnattributedThreadViolation(final HaybaleCompatibilityConfig config) {
        if (!config.recordRuntimeFailures()) {
            return;
        }
        this.unattributedThreadViolations.incrementAndGet();
    }

    public long unattributedThreadViolations() {
        return this.unattributedThreadViolations.get();
    }

    public void recordUnattributedUnsupportedApi(final HaybaleCompatibilityConfig config) {
        if (!config.recordRuntimeFailures()) {
            return;
        }
        this.unattributedUnsupportedApiErrors.incrementAndGet();
    }

    public long unattributedUnsupportedApiErrors() {
        return this.unattributedUnsupportedApiErrors.get();
    }

    public long countByStatus(final PluginCompatibilityStatus status) {
        long count = 0L;
        for (final PluginRecord record : this.records.values()) {
            if (record.status() == status) {
                count++;
            }
        }
        return count;
    }

    public long totalPluginFailures() {
        long total = 0L;
        for (final PluginRecord record : this.records.values()) {
            total += record.totalFailures();
        }
        return total;
    }

    /**
     * Resets all recorded runtime failure counters and samples across every evaluated plugin
     * and unattributed counter while preserving plugin compatibility evaluations.
     *
     * @return total number of recorded failure events cleared
     */
    public long resetFailures() {
        long cleared = this.unattributedThreadViolations.getAndSet(0L)
            + this.unattributedUnsupportedApiErrors.getAndSet(0L);
        for (final PluginRecord record : this.records.values()) {
            cleared += record.resetFailures();
        }
        return cleared;
    }

    public void clear() {
        this.records.clear();
        this.unattributedThreadViolations.set(0L);
        this.unattributedUnsupportedApiErrors.set(0L);
        this.resetBridgeHits();
    }
}
