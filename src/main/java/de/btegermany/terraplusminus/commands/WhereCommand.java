package de.btegermany.terraplusminus.commands;

import com.alpsbte.alpslib.utils.MapLink;
import com.alpsbte.alpslib.utils.MapLinks;
import de.btegermany.terraplusminus.Terraplusminus;
import de.btegermany.terraplusminus.utils.MapLinkConfiguration;
import de.btegermany.terraplusminus.utils.Permission;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.buildtheearth.terraminusminus.generator.EarthGeneratorSettings;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public class WhereCommand implements BasicCommand {

    private final EarthGeneratorSettings bteGeneratorSettings = EarthGeneratorSettings.parse(EarthGeneratorSettings.BTE_DEFAULT_SETTINGS);

    @Override
    public boolean canUse(final @NonNull CommandSender sender) {
        return sender instanceof Player && Permission.WHERE_CMD.isGrantedTo(sender);
    }

    @Override
    public void execute(@NonNull CommandSourceStack stack, String @Nullable [] args) {
        if (!(stack.getSender() instanceof Player player)) return; // Will not happen because of Brigadier

        int xOffset = Terraplusminus.getPlugin(Terraplusminus.class).getConfig().getInt("terrain_offset.x");
        int zOffset = Terraplusminus.getPlugin(Terraplusminus.class).getConfig().getInt("terrain_offset.z");

        TextComponent.Builder message = Component.text()
                .append(LegacyComponentSerializer.legacySection().deserialize(Terraplusminus.getPlugin(Terraplusminus.class).getConfig().getString("prefix", "")));

        double playerX = player.getLocation().getX() - xOffset;
        double playerZ = player.getLocation().getZ() - zOffset;
        try {
            double[] coordinates = this.bteGeneratorSettings.projection().toGeo(playerX, playerZ);
            message.append(Component.text("Your coordinates are:", NamedTextColor.GRAY));
            message.appendNewline();
            message.append(Component.text(coordinates[1] + ", " + coordinates[0], NamedTextColor.DARK_GRAY)
                    .clickEvent(ClickEvent.copyToClipboard(coordinates[1] + ", " + coordinates[0]))
                    .hoverEvent(HoverEvent.showText(Component.text("Click to copy coordinates to clipboard.", NamedTextColor.GRAY))));
            message.append(Component.text(".", NamedTextColor.GRAY));
            MapLinks links = new MapLinks(coordinates[1], coordinates[0],
                    MapLinkConfiguration.fromEntries(Terraplusminus.getPlugin(Terraplusminus.class).getConfig().getMapList("map_links")));
            message.appendNewline();
            for (MapLink link : links) {
                message.append(Component.text()
                        .append(Component.text("[", NamedTextColor.GRAY))
                        .append(Component.text(link.name(), NamedTextColor.GREEN))
                        .append(Component.text("]", NamedTextColor.GRAY))
                        .clickEvent(ClickEvent.openUrl(link.url()))
                                .hoverEvent(HoverEvent.showText(Component.text("Click here to view in " + link.name() + ".", NamedTextColor.GRAY))))
                        .appendSpace();
            }
        } catch (OutOfProjectionBoundsException _) {
            message.append(Component.text("You are currently outside of the world's projection and your location in the Minecraft world has no equivalent on Earth.", NamedTextColor.RED));
        }
        player.sendMessage(message.build());
    }
}
