package de.btegermany.terraplusminus.utils;

import org.bukkit.plugin.java.JavaPlugin;
import org.lushplugins.pluginupdater.paper.api.PaperUpdater;

public class Updater {
    public Updater(JavaPlugin plugin) {
        PaperUpdater.builder(plugin)
                .github(github -> github.repo("BTE-Germany/TerraPlusMinus"))
                .notify(true)
                .notificationPermission(Permission.UPDATENOTIFY.getNode())
                .build();
    }
}
