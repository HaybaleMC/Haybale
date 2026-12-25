package io.haybale.haybale.perf;

import io.haybale.haybale.compat.HaybaleCompatibilityManager;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import org.jspecify.annotations.NullMarked;

/**
 * Dynamic Activation of Brain (DAB) controller for Haybale.
 * <p>
 * Smoothly reduces AI tick frequency for distant idle mobs while keeping nearby mobs,
 * combat targets, injured/riding/leashed entities, and urgent villagers (trading, sleeping,
 * panicking, raids) at full vanilla speed. Designed exclusively for region-owned tick threads.
 */
@NullMarked
public final class HaybaleDabController {

    public static final int DEFAULT_START_DISTANCE = 12;
    public static final int DEFAULT_MAX_TICK_FREQ = 20;
    public static final int DEFAULT_ACTIVATION_DIST_MOD = 8;
    public static final int MIN_START_DISTANCE = 1;
    public static final int MIN_MAX_TICK_FREQ = 1;
    public static final int MAX_MAX_TICK_FREQ = 100;
    public static final int MIN_ACTIVATION_DIST_MOD = 1;
    public static final int MAX_ACTIVATION_DIST_MOD = 16;

    private HaybaleDabController() {
    }

    public record DabConfig(
        boolean enabled,
        int startDistance,
        int maxTickFreq,
        int activationDistMod,
        Set<String> blacklistedEntities
    ) {

        public DabConfig {
            if (startDistance < MIN_START_DISTANCE) {
                throw new IllegalArgumentException(
                    "performance.dab.start-distance must be >= " + MIN_START_DISTANCE + ", got " + startDistance
                );
            }
            if (maxTickFreq < MIN_MAX_TICK_FREQ || maxTickFreq > MAX_MAX_TICK_FREQ) {
                throw new IllegalArgumentException(
                    "performance.dab.max-tick-freq must be between " + MIN_MAX_TICK_FREQ + " and " + MAX_MAX_TICK_FREQ
                        + ", got " + maxTickFreq
                );
            }
            if (activationDistMod < MIN_ACTIVATION_DIST_MOD || activationDistMod > MAX_ACTIVATION_DIST_MOD) {
                throw new IllegalArgumentException(
                    "performance.dab.activation-dist-mod must be between " + MIN_ACTIVATION_DIST_MOD + " and " + MAX_ACTIVATION_DIST_MOD
                        + ", got " + activationDistMod
                );
            }
            blacklistedEntities = normalizeEntitySet(blacklistedEntities);
        }

        public long startDistanceSqr() {
            return (long) this.startDistance * (long) this.startDistance;
        }

        public static DabConfig defaults() {
            return new DabConfig(
                true,
                DEFAULT_START_DISTANCE,
                DEFAULT_MAX_TICK_FREQ,
                DEFAULT_ACTIVATION_DIST_MOD,
                Set.of()
            );
        }

        public static DabConfig disabled() {
            return new DabConfig(
                false,
                DEFAULT_START_DISTANCE,
                DEFAULT_MAX_TICK_FREQ,
                DEFAULT_ACTIVATION_DIST_MOD,
                Set.of()
            );
        }

        public static String normalizeEntityKey(final String raw) {
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            if (normalized.startsWith("minecraft:")) {
                normalized = normalized.substring("minecraft:".length());
            }
            return normalized;
        }

        private static Set<String> normalizeEntitySet(final Collection<String> input) {
            if (input.isEmpty()) {
                return Set.of();
            }
            final Set<String> out = new LinkedHashSet<>(input.size());
            for (final String raw : input) {
                final String normalized = normalizeEntityKey(raw);
                if (!normalized.isEmpty()) {
                    out.add(normalized);
                }
            }
            return out.isEmpty() ? Set.of() : Collections.unmodifiableSet(out);
        }
    }

    public static int computePriority(final double distanceSqr, final DabConfig config) {
        if (!config.enabled() || distanceSqr <= config.startDistanceSqr()) {
            return 1;
        }
        final long raw = ((long) distanceSqr) >> config.activationDistMod();
        if (raw <= 1L) {
            return 1;
        }
        return raw >= config.maxTickFreq() ? config.maxTickFreq() : (int) raw;
    }

    public static void updateEntityPriority(
        final Entity entity,
        final Player player,
        final long currentTick
    ) {
        if (!(entity instanceof Mob)) {
            return;
        }
        final DabConfig config = HaybaleCompatibilityManager.getConfig().dab();
        final int priority;
        if (!config.enabled() || entity.defaultActivationState || isBlacklisted(entity, config)) {
            priority = 1;
        } else {
            priority = computePriority(player.distanceToSqr(entity), config);
        }

        if (entity.haybale$dabUpdatedTick != currentTick) {
            entity.haybale$dabUpdatedTick = currentTick;
            entity.haybale$activatedPriority = priority;
        } else if (priority < entity.haybale$activatedPriority) {
            entity.haybale$activatedPriority = priority;
        }
    }

    public static boolean shouldThrottleBrainTick(final LivingEntity body) {
        final DabConfig config = HaybaleCompatibilityManager.getConfig().dab();
        if (!config.enabled() || body.tickCount < 20) {
            return false;
        }
        if (isUrgentOrExempt(body, config)) {
            return false;
        }
        final int priority = resolveEffectivePriority(body, config);
        if (priority <= 1) {
            return false;
        }
        if (++body.haybale$brainTickCounter < priority) {
            return true;
        }
        body.haybale$brainTickCounter = 0;
        return false;
    }

    public static int goalSelectorInterval(final Mob mob) {
        final DabConfig config = HaybaleCompatibilityManager.getConfig().dab();
        if (!config.enabled() || mob.tickCount < 20) {
            return 2;
        }
        if (isUrgentOrExempt(mob, config)) {
            return 2;
        }
        final int priority = resolveEffectivePriority(mob, config);
        return Math.max(2, priority);
    }

    private static int resolveEffectivePriority(final LivingEntity entity, final DabConfig config) {
        final var worldData = entity.level().getCurrentWorldData();
        if (worldData == null) {
            return 1;
        }
        final long currentTick = worldData.regionData.getCurrentTick();
        if (entity.haybale$dabUpdatedTick == currentTick) {
            return entity.haybale$activatedPriority;
        }
        return config.maxTickFreq();
    }

    private static boolean isUrgentOrExempt(final LivingEntity body, final DabConfig config) {
        if (body.defaultActivationState || body.hurtTime > 0 || body.isVehicle() || body.isPassenger()) {
            return true;
        }
        if (body instanceof Mob mob && (mob.getTarget() != null || mob.isLeashed())) {
            return true;
        }
        if (body instanceof Villager villager) {
            if (villager.isTrading() || villager.isSleeping()) {
                return true;
            }
            final Brain<Villager> brain = villager.getBrain();
            if (brain.isActive(Activity.PANIC)
                || brain.isActive(Activity.RAID)
                || brain.isActive(Activity.PRE_RAID)
                || brain.isActive(Activity.HIDE)) {
                return true;
            }
        }
        return isBlacklisted(body, config);
    }

    private static boolean isBlacklisted(final Entity entity, final DabConfig config) {
        final Set<String> blacklisted = config.blacklistedEntities();
        if (blacklisted.isEmpty()) {
            return false;
        }
        final String path = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
        return blacklisted.contains(path);
    }
}
