package io.haybale.legacytest;

import io.haybale.testplugin.HaybaleCompatTestPlugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Unmarked legacy test plugin (folia-supported = false) used to validate Haybale HB-03 experimental approval,
 * dependency ordering, HB-04 legacy scheduler bridge, and clean disable lifecycle.
 */
public final class HaybaleLegacyTestPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        final int order = HaybaleCompatTestPlugin.nextEnableOrder();
        HaybaleCompatTestPlugin.markLegacyEnabled(order);
        getLogger().info("HaybaleLegacyTest enabled (order=" + order + ", isFoliaSupported=" + getPluginMeta().isFoliaSupported() + ")");
    }

    @Override
    public void onDisable() {
        HaybaleCompatTestPlugin.markLegacyDisabled();
        getLogger().info("HaybaleLegacyTest disabled cleanly");
    }
}
