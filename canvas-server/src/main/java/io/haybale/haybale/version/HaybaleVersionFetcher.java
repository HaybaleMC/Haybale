package io.haybale.haybale.version;

import com.destroystokyo.paper.util.VersionFetcher;
import io.papermc.paper.ServerBuildInfo;
import io.papermc.paper.ServerBuildInfoImpl;
import java.lang.management.ManagementFactory;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import static net.kyori.adventure.text.Component.text;

/**
 * Version fetcher for Haybale (Haybale), reporting local build metadata and upstream Canvas/Folia foundation
 * without polling upstream CanvasMC Jenkins endpoints.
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

    public static final String UPSTREAM_FOUNDATION = "Canvas / Folia (GPL-3.0)";

    @Override
    public long getCacheTime() {
        return Long.MIN_VALUE;
    }

    @Override
    public Component getVersionMessage() {
        final ServerBuildInfo buildInfo = ServerBuildInfo.buildInfo();
        return text(buildInfo.brandName() + " " + buildInfo.asString(ServerBuildInfo.StringRepresentation.VERSION_FULL), INFORMATION);
    }

    @Override
    public @Nullable Component getFullOutMessage() {
        return buildVersionComponent(ServerBuildInfo.buildInfo());
    }

    public static Component buildVersionComponent(final ServerBuildInfo buildInfo) {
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
        builder.append(text(buildInfo.gitBranch().orElse("unknown-branch"), SECONDARY));

        if (buildInfo.buildNumber().isPresent()) {
            builder.append(text("#" + buildInfo.buildNumber().getAsInt(), BADGE_BUILD, TextDecoration.BOLD));
        } else {
            builder.append(text("-DEV", BADGE_DEV, TextDecoration.BOLD));
        }

        if (buildInfo.gitCommit().isPresent()) {
            builder.append(text(" [" + buildInfo.gitCommit().get() + "]", INFORMATION));
        }

        builder.append(text(" | ", MUTED, TextDecoration.BOLD));
        builder.append(text(UPSTREAM_FOUNDATION, SECONDARY));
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
        builder.append(text(" | CPUs ", PRIMARY));
        builder.append(text(String.valueOf(Runtime.getRuntime().availableProcessors()), INFORMATION));

        return builder.build();
    }
}
