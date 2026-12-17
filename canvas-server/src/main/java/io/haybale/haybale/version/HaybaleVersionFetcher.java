package io.haybale.haybale.version;

import com.destroystokyo.paper.util.VersionFetcher;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.papermc.paper.ServerBuildInfo;
import io.papermc.paper.ServerBuildInfoImpl;
import java.io.BufferedReader;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import oshi.spi.SystemInfoFactory;

import static net.kyori.adventure.text.Component.text;

/**
 * Version fetcher for Haybale, reporting build metadata, cached processor info, upstream Canvas/Folia
 * foundation, and a lightweight cached GitHub Releases update check against {@code HaybaleMC/Haybale}.
 */
@NullMarked
public final class HaybaleVersionFetcher implements VersionFetcher {

    private static final TextColor HEADER = TextColor.color(0xFACC15);
    private static final TextColor PRIMARY = TextColor.color(0xCA8A04);
    private static final TextColor SECONDARY = TextColor.color(0xFDE047);
    private static final TextColor INFORMATION = TextColor.color(0xFEF9C3);
    private static final TextColor MUTED = TextColor.color(0x94A3B8);
    private static final TextColor BADGE_DEV = TextColor.color(0xF59E0B);
    private static final TextColor BADGE_BUILD = TextColor.color(0x22C55E);

    public static final String UPSTREAM_FOUNDATION = "Canvas (GPL-3.0)";
    private static final String RELEASES_API_URL = "https://api.github.com/repos/HaybaleMC/Haybale/releases?per_page=20";
    private static final String RELEASES_PAGE_BASE = "https://github.com/HaybaleMC/Haybale/releases/tag/";
    private static final long UPDATE_CACHE_TTL_MS = 12L * 60L * 1000L;
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(3);

    private static volatile @Nullable CachedUpdateStatus cachedUpdate;

    public enum UpdateState {
        UP_TO_DATE,
        BEHIND,
        UNAVAILABLE
    }

    public record UpdateStatus(UpdateState state, int distance, @Nullable String latestTag) {
        public static final UpdateStatus UNAVAILABLE = new UpdateStatus(UpdateState.UNAVAILABLE, 0, null);
    }

    private record CachedUpdateStatus(UpdateStatus status, long fetchedAtMs) {
    }

    @Override
    public long getCacheTime() {
        return UPDATE_CACHE_TTL_MS;
    }

    @Override
    public Component getVersionMessage() {
        final ServerBuildInfo buildInfo = ServerBuildInfo.buildInfo();
        return text(buildInfo.brandName() + " " + buildInfo.asString(ServerBuildInfo.StringRepresentation.VERSION_FULL), INFORMATION);
    }

    @Override
    public @Nullable Component getFullOutMessage() {
        final ServerBuildInfo buildInfo = ServerBuildInfo.buildInfo();
        return buildVersionComponent(buildInfo, fetchUpdateStatus(buildInfo));
    }

    public static @Nullable UpdateStatus getCachedUpdateStatus() {
        final CachedUpdateStatus cached = cachedUpdate;
        if (cached == null) {
            return null;
        }
        if (System.currentTimeMillis() - cached.fetchedAtMs() > UPDATE_CACHE_TTL_MS) {
            return null;
        }
        return cached.status();
    }

    public static Component buildVersionComponent(final ServerBuildInfo buildInfo) {
        return buildVersionComponent(buildInfo, null);
    }

    public static Component buildVersionComponent(
        final ServerBuildInfo buildInfo,
        final @Nullable UpdateStatus updateStatus
    ) {
        final TextComponent.Builder builder = text();
        final String vendor = buildInfo instanceof ServerBuildInfoImpl impl
            ? impl.brandVendor().orElse("Haybale")
            : "Haybale";
        final String website = buildInfo instanceof ServerBuildInfoImpl impl
            ? impl.brandWebsite().orElse("https://github.com/HaybaleMC/Haybale")
            : "https://github.com/HaybaleMC/Haybale";

        final Component brandHover = Component.textOfChildren(
            text(buildInfo.brandName(), HEADER, TextDecoration.BOLD),
            text(" by ", PRIMARY),
            text(vendor, HEADER, TextDecoration.BOLD),
            text("\nFoundation: ", PRIMARY),
            text(UPSTREAM_FOUNDATION, INFORMATION),
            text("\nBrand ID: ", PRIMARY),
            text(buildInfo.brandId().asString(), SECONDARY),
            text("\n" + website, INFORMATION, TextDecoration.UNDERLINED)
        );

        builder.append(text("[", MUTED, TextDecoration.BOLD));
        builder.append(text(buildInfo.brandName(), HEADER, TextDecoration.BOLD)
            .hoverEvent(HoverEvent.showText(brandHover))
            .clickEvent(ClickEvent.openUrl(website)));
        builder.append(text("] ", MUTED, TextDecoration.BOLD));
        builder.append(text("MC " + buildInfo.minecraftVersionName(), HEADER));
        builder.append(text(" | ", MUTED, TextDecoration.BOLD));
        final String branch = buildInfo.gitBranch().orElse("unknown-branch");
        builder.append(text(branch, SECONDARY));

        if (buildInfo.buildNumber().isPresent()) {
            builder.append(text("#" + buildInfo.buildNumber().getAsInt(), BADGE_BUILD, TextDecoration.BOLD));
        } else if (!branch.startsWith("v")) {
            builder.append(text("-DEV", BADGE_DEV, TextDecoration.BOLD));
        }

        if (buildInfo.gitCommit().isPresent()) {
            builder.append(text(" [" + buildInfo.gitCommit().get() + "]", INFORMATION));
        }

        builder.append(text(" | ", MUTED, TextDecoration.BOLD));
        builder.append(text(UPSTREAM_FOUNDATION, SECONDARY));

        if (updateStatus != null && updateStatus.state() == UpdateState.UP_TO_DATE) {
            builder.append(text(" | ", MUTED, TextDecoration.BOLD));
            builder.append(text("Up to date", BADGE_BUILD, TextDecoration.BOLD)
                .hoverEvent(HoverEvent.showText(text(
                    "Running the latest Haybale release for MC " + buildInfo.minecraftVersionName(),
                    INFORMATION
                ))));
        } else if (updateStatus != null && updateStatus.state() == UpdateState.BEHIND && updateStatus.distance() > 0) {
            final String label = updateStatus.distance() == 1
                ? "1 build behind"
                : updateStatus.distance() + " builds behind";
            final String releaseUrl = updateStatus.latestTag() != null
                ? RELEASES_PAGE_BASE + updateStatus.latestTag()
                : "https://github.com/HaybaleMC/Haybale/releases";
            builder.append(text(" | ", MUTED, TextDecoration.BOLD));
            builder.append(text(label, BADGE_DEV, TextDecoration.BOLD)
                .hoverEvent(HoverEvent.showText(text(
                    "Latest release: " + (updateStatus.latestTag() != null ? updateStatus.latestTag() : "GitHub Releases")
                        + " (click to open)",
                    INFORMATION
                )))
                .clickEvent(ClickEvent.openUrl(releaseUrl)));
        }

        builder.appendNewline();

        final String javaSpecVersion = System.getProperty("java.specification.version", "unknown");
        final String javaVendor = System.getProperty("java.vendor", "unknown");
        final String osName = System.getProperty("os.name", "unknown");
        final String osArch = System.getProperty("os.arch", "unknown");
        final List<String> inputArguments = ManagementFactory.getRuntimeMXBean().getInputArguments();

        builder.append(text(">> ", MUTED, TextDecoration.BOLD));
        builder.append(text("Java ", PRIMARY));
        builder.append(text(javaSpecVersion + " (" + javaVendor + ")", INFORMATION));
        builder.append(text(" | OS ", PRIMARY));
        builder.append(text(osName + " " + osArch, SECONDARY));
        if (!inputArguments.isEmpty()) {
            builder.append(text(" [flags]", SECONDARY)
                .hoverEvent(HoverEvent.showText(text(String.join(" ", inputArguments), INFORMATION)))
                .clickEvent(ClickEvent.copyToClipboard(String.join(" ", inputArguments))));
        }
        builder.appendNewline();

        final long maxMem = Runtime.getRuntime().maxMemory();
        builder.append(text(">> ", MUTED, TextDecoration.BOLD));
        builder.append(text("Memory ", PRIMARY));
        if (maxMem == Long.MAX_VALUE) {
            builder.append(text("unlimited", INFORMATION));
        } else {
            builder.append(text(String.format("%.1f GB", maxMem / (1024.0 * 1024.0 * 1024.0)), INFORMATION));
        }
        final int cpuCount = Runtime.getRuntime().availableProcessors();
        final @Nullable String processorName = getProcessorName();
        if (processorName != null) {
            builder.append(text(" | CPU ", PRIMARY));
            builder.append(text(processorName, SECONDARY));
            builder.append(text(" (", PRIMARY));
            builder.append(text(String.valueOf(cpuCount), INFORMATION));
            builder.append(text(")", PRIMARY));
        } else {
            builder.append(text(" | CPUs ", PRIMARY));
            builder.append(text(String.valueOf(cpuCount), INFORMATION));
        }

        return builder.build();
    }

    public static @Nullable String getProcessorName() {
        return ProcessorNameHolder.NAME;
    }

    public static void scheduleStartupUpdateCheck(final org.slf4j.Logger logger) {
        final ServerBuildInfo buildInfo = ServerBuildInfo.buildInfo();
        if (buildInfo.buildNumber().isEmpty()) {
            return;
        }
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            final UpdateStatus status = fetchUpdateStatus(buildInfo);
            if (status.state() == UpdateState.BEHIND && status.distance() > 0 && status.latestTag() != null) {
                final String buildsLabel = status.distance() == 1 ? "1 build" : status.distance() + " builds";
                logger.warn(
                    "You are running {} behind the latest Haybale release ({}). Download: {}{}",
                    buildsLabel,
                    status.latestTag(),
                    RELEASES_PAGE_BASE,
                    status.latestTag()
                );
            }
        });
    }

    static UpdateStatus fetchUpdateStatus(final ServerBuildInfo buildInfo) {
        final OptionalInt buildNumber = buildInfo.buildNumber();
        if (buildNumber.isEmpty()) {
            return UpdateStatus.UNAVAILABLE;
        }
        final UpdateStatus cached = getCachedUpdateStatus();
        if (cached != null) {
            return cached;
        }
        try {
            final HttpClient client = HttpClient.newBuilder()
                .connectTimeout(HTTP_TIMEOUT)
                .build();
            final HttpRequest request = HttpRequest.newBuilder(URI.create(RELEASES_API_URL))
                .timeout(HTTP_TIMEOUT)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Haybale/" + buildInfo.minecraftVersionName())
                .GET()
                .build();
            final HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return UpdateStatus.UNAVAILABLE;
            }
            final UpdateStatus parsed = parseReleasesJson(
                response.body(),
                buildInfo.minecraftVersionName(),
                buildNumber.getAsInt()
            );
            if (parsed.state() != UpdateState.UNAVAILABLE) {
                cachedUpdate = new CachedUpdateStatus(parsed, System.currentTimeMillis());
            }
            return parsed;
        } catch (final Throwable ignored) {
            return UpdateStatus.UNAVAILABLE;
        }
    }

    public static UpdateStatus parseReleasesJson(
        final String json,
        final String minecraftVersion,
        final int currentBuild
    ) {
        if (json.isBlank() || minecraftVersion.isBlank() || currentBuild < 0) {
            return UpdateStatus.UNAVAILABLE;
        }
        try {
            final JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonArray()) {
                return UpdateStatus.UNAVAILABLE;
            }
            final String prefix = "v" + minecraftVersion + "-";
            final JsonArray releases = root.getAsJsonArray();
            int latestBuild = -1;
            String latestTag = null;
            for (final JsonElement elem : releases) {
                if (!elem.isJsonObject()) {
                    continue;
                }
                final JsonObject obj = elem.getAsJsonObject();
                if (obj.has("draft") && obj.get("draft").isJsonPrimitive() && obj.get("draft").getAsBoolean()) {
                    continue;
                }
                if (!obj.has("tag_name") || !obj.get("tag_name").isJsonPrimitive()) {
                    continue;
                }
                final String tag = obj.get("tag_name").getAsString();
                if (!tag.startsWith(prefix)) {
                    continue;
                }
                final String suffix = tag.substring(prefix.length());
                try {
                    final int build = Integer.parseInt(suffix);
                    if (build > latestBuild) {
                        latestBuild = build;
                        latestTag = tag;
                    }
                } catch (final NumberFormatException ignored) {
                    // Ignore non-numeric tags (e.g. v26.3-beta)
                }
            }
            if (latestBuild < 0 || latestTag == null) {
                return UpdateStatus.UNAVAILABLE;
            }
            if (latestBuild <= currentBuild) {
                return new UpdateStatus(UpdateState.UP_TO_DATE, 0, latestTag);
            }
            return new UpdateStatus(UpdateState.BEHIND, latestBuild - currentBuild, latestTag);
        } catch (final Throwable ignored) {
            return UpdateStatus.UNAVAILABLE;
        }
    }

    public static @Nullable String readLinuxProcCpuInfo(final Path procCpuInfo) {
        if (!Files.isReadable(procCpuInfo)) {
            return null;
        }
        try (final BufferedReader reader = Files.newBufferedReader(procCpuInfo)) {
            String line;
            while ((line = reader.readLine()) != null) {
                final int colon = line.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                final String key = line.substring(0, colon).trim();
                if (key.equals("model name") || key.equals("Model") || key.equals("Hardware")) {
                    final String normalized = normalizeProcessorName(line.substring(colon + 1));
                    if (normalized != null) {
                        return normalized;
                    }
                }
            }
        } catch (final Throwable ignored) {
            return null;
        }
        return null;
    }

    private static @Nullable String normalizeProcessorName(final @Nullable String raw) {
        if (raw == null) {
            return null;
        }
        final String normalized = raw.trim().replaceAll("\\s+", " ");
        return normalized.isEmpty() ? null : normalized;
    }

    private static final class ProcessorNameHolder {
        static final @Nullable String NAME = detectProcessorName();

        private static @Nullable String detectProcessorName() {
            try {
                final String normalized = normalizeProcessorName(
                    SystemInfoFactory.create().getHardware().getProcessor().getProcessorIdentifier().getName()
                );
                if (normalized != null) {
                    return normalized;
                }
            } catch (final Throwable ignored) {
                // Fall back to /proc/cpuinfo inside minimal Linux containers
            }
            return readLinuxProcCpuInfo(Path.of("/proc/cpuinfo"));
        }
    }
}
