package de.btegermany.terraplusminus.commands;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.LiteralCommandNode;
import de.btegermany.terraplusminus.Terraplusminus;
import de.btegermany.terraplusminus.gen.RealWorldGenerator;
import de.btegermany.terraplusminus.utils.ConfigurationHelper;
import de.btegermany.terraplusminus.utils.LinkedWorld;
import de.btegermany.terraplusminus.utils.Permission;
import de.btegermany.terraplusminus.utils.Properties;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import net.buildtheearth.terraminusminus.generator.EarthGeneratorSettings;
import net.buildtheearth.terraminusminus.projection.GeographicProjection;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
import net.buildtheearth.terraminusminus.substitutes.ChunkPos;
import net.buildtheearth.terraminusminus.util.geo.CoordinateParseUtils;
import net.buildtheearth.terraminusminus.util.geo.LatLng;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Command handler for the /tpll command.
 * <p>
 * This command allows players to teleport to real-world geographic coordinates (latitude/longitude)
 * within a Terraplusminus world. It supports:
 * <ul>
 *     <li>Direct teleportation using latitude and longitude</li>
 *     <li>Optional height specification</li>
 *     <li>Teleporting other players (with appropriate permissions)</li>
 *     <li>Cross-world teleportation via Multiverse or Proxy</li>
 * </ul>
 *
 * @see RealWorldGenerator
 * @see ConfigurationHelper
 */
public class TpllCommand {

    // <editor-fold desc="Constants and Fields">
    public static final String LAT_LON_HEIGHT = "latLonHeight";

    static String prefix;
    // </editor-fold>

    // <editor-fold desc="Core Teleportation Logic">

    /**
     * Executes the teleportation logic for a player to geographic coordinates.
     * <p>
     * This method:
     * <ol>
     *     <li>Validates the world is a Terraplusminus world</li>
     *     <li>Parses the coordinates from the arguments</li>
     *     <li>Checks boundary restrictions</li>
     *     <li>Checks the permission to teleport into ungenerated chunks</li>
     *     <li>Handles cross-world teleportation if needed</li>
     *     <li>Performs the actual teleport</li>
     * </ol>
     *
     * @param sender The command sender (may differ from target for force-teleports)
     * @param target The player to teleport
     * @param args   The coordinate arguments string (latitude, longitude, optional height)
     */
    private static void execute(CommandSender sender, @NonNull Player target, @NonNull String args) {
        World tpWorld = target.getWorld();
        FileConfiguration config = Terraplusminus.getPlugin(Terraplusminus.class).getConfig();
        double minLat = config.getDouble(Properties.MIN_LAT);
        double maxLat = config.getDouble(Properties.MAX_LAT);
        double minLon = config.getDouble(Properties.MIN_LON);
        double maxLon = config.getDouble(Properties.MAX_LON);

        ChunkGenerator generator = tpWorld.getGenerator();
        RealWorldGenerator terraGenerator = null;
        if (!(generator instanceof RealWorldGenerator tg)) {
            var worlds = Bukkit.getWorlds();
            if (Permission.TPLL_OTHER_WORLD_CMD.isGrantedTo(target)) {
                for (var world : worlds) {
                    if (world.getGenerator() instanceof RealWorldGenerator gen) {
                        terraGenerator = gen;
                        tpWorld = world;
                        break;
                    }
                }
            }

            if (terraGenerator == null) {
                sender.sendMessage(prefix + "§cYou cannot use /tpll in this world.");
                Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().warn("This is not a Terraplusminus world: {}." +
                        "The world generator must be set to Terraplusminus for T+- to work." +
                        "Remove the permission t+-.tpll for this world if you don't want to see this warning.", tpWorld.getName());
                return;
            }
        } else {
            terraGenerator = tg;
        }
        EarthGeneratorSettings generatorSettings = terraGenerator.getSettings();
        GeographicProjection projection = generatorSettings.projection();
        LatLongHeight latLngHeight = parseArguments(args);

        if (latLngHeight.latLng() == null) {
            sendUsageMessage(sender);
            return;
        }

        double x;
        double z;
        try {
            double[] mcCoordinates = projection.fromGeo(latLngHeight.latLng().getLng(), latLngHeight.latLng().getLat()); // projection.fromGeo is eccentric and expects lon, lat
            x = mcCoordinates[0]; // These Coordinates already contains the configured offsets
            z = mcCoordinates[1];
        } catch (OutOfProjectionBoundsException _) {
            sender.sendMessage(prefix + "§cLocation is not within projection bounds.");
            return;
        }

        boolean playerItselfIsTeleporting = sender == target;

        if (playerItselfIsTeleporting && minLat != 0 && maxLat != 0 && minLon != 0 && maxLon != 0 &&
                !Permission.ADMIN.isGrantedTo(sender) &&
                (latLngHeight.latLng().getLat() < minLat || latLngHeight.latLng().getLng() < minLon || latLngHeight.latLng().getLat() > maxLat || latLngHeight.latLng().getLng() > maxLon)) {
            sender.sendMessage(prefix + "§cYou cannot tpll to these coordinates, because this area is being worked on by another build team.");
            return;
        }

        // Has to happen before any height lookup, because e.g. World#getHighestBlockYAt already generates the chunk
        if (!isPermittedToTeleport(target, tpWorld, x, z)) return;

        int yOffset = terraGenerator.getYOffset();

        if (!config.getBoolean(Properties.LINKED_WORLDS_ENABLED) && latLngHeight.height() == null) {
            Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Fetching elevation from Heightmap...");
            finalizeTeleport(target,
                    tpWorld,
                    new Vector(x, tpWorld.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z)) + 1d, z),
                    latLngHeight.latLng(),
                    yOffset);
            return;
        }

        if (config.getBoolean(Properties.LINKED_WORLDS_ENABLED) &&
                config.getString(Properties.LINKED_WORLDS_METHOD, "").equalsIgnoreCase(Properties.NonConfigurable.METHOD_MV)
                && latLngHeight.height() == null) {
            Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Try to fetch elevation from Heightmaps...");
            if (getHeightFromMapsAndTeleportIfThere(target, tpWorld, latLngHeight, yOffset, x, z)) return;
        }

        if (latLngHeight.height() == null) {
            Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Fetching elevation from API...");
            int roundedX = (int) Math.round(x);
            int roundedZ = (int) Math.round(z);
            int chunkX = ChunkPos.blockToCube(roundedX);
            int chunkZ = ChunkPos.blockToCube(roundedZ);
            World finalTpWorld = tpWorld;
            terraGenerator.getBaseHeightAsync(chunkX, chunkZ)
                    .thenAcceptAsync(baseHeight ->
                            finalizeTeleport(target,
                                    finalTpWorld,
                                    new Vector(x, baseHeight.surfaceHeight(roundedX - ChunkPos.cubeToMinBlock(chunkX),
                                            roundedZ - ChunkPos.cubeToMinBlock(chunkZ)) + yOffset + 1d, z),
                                    latLngHeight.latLng(),
                                    yOffset
                            )).exceptionally(ex -> {
                        target.sendMessage(Component.text(prefix).append(Component.text("This location is currently unavailable. Please try again later.", NamedTextColor.RED)));
                        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().error("Error while fetching elevation from API for tpll!", ex);
                        return null;
                    });
        } else {
            finalizeTeleport(target, tpWorld, new Vector(x, latLngHeight.height() + yOffset, z), latLngHeight.latLng(), yOffset);
        }
    }

    /**
     * Checks whether the target may be teleported to the given destination inside the given world.
     * <p>
     * Teleporting to a location whose chunk is not generated yet triggers the generation of that chunk, which is
     * gated behind {@code t+-.tpll.ungenerated-chunks}. The node is inherited from {@code t+-.tpll}, so existing
     * setups keep working and it only has to be denied explicitly for players (e.g. visitors) which should not
     * generate new chunks.
     * <p>
     * The target is checked instead of the sender, because for the {@code SERVER} linked-worlds method the
     * destination server runs /tpll again as the target on arrival, so this keeps the enforced permission the same
     * on every server. Must be called before any height lookup, because e.g. {@link World#getHighestBlockYAt(int, int)}
     * already generates the chunk. The chunk is derived with floor semantics, so the check inspects exactly the
     * chunk the teleport lands in (like {@link Location#getBlockX()}).
     *
     * @param target The player to teleport
     * @param world  The world the destination lies in
     * @param x      The destination x coordinate
     * @param z      The destination z coordinate
     * @return {@code true} if the teleport may be performed, {@code false} if it was denied and the target was notified
     */
    private static boolean isPermittedToTeleport(@NonNull Player target, @NonNull World world, double x, double z) {
        if (Permission.TPLL_UNGENERATED_CHUNKS.isGrantedTo(target)) {
            return true;
        }

        int chunkX = ChunkPos.blockToCube((int) Math.floor(x));
        int chunkZ = ChunkPos.blockToCube((int) Math.floor(z));
        if (world.isChunkGenerated(chunkX, chunkZ)) {
            return true;
        }

        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Denied tpll into the ungenerated chunk ({}, {}) of world '{}' for '{}', missing {}",
                chunkX, chunkZ, world.getName(), target.getName(), Permission.TPLL_UNGENERATED_CHUNKS.getNode());
        target.sendMessage(prefix + "§cYou cannot tpll to these coordinates, because the chunk is not generated yet and you are not allowed to generate new chunks.");
        return false;
    }

    /**
     * Teleports a player to a higher-elevation linked Multiverse world or another server.
     * <p>
     * Used when the target height exceeds the current world's maximum height.
     *
     * @param target    The player to teleport
     * @param isNext    Teleport to next or previous world?
     * @param geoCoords The parsed latitude, longitude
     * @param mcCoords  The calculated Minecraft X/Y/Z coordinates
     * @param yOff      The configured Y-offset - used for calculating the new right height
     */
    private static void handleLinkedWorlds(Player target, boolean isNext, LatLng geoCoords, @NonNull Vector mcCoords, double yOff) {
        handleLinkedWorlds(target, isNext, geoCoords, mcCoords, yOff, target.getWorld().getName(), 0);
    }

    /**
     * Teleports a player to a higher-elevation linked Multiverse world or another server.
     * <p>
     * Used when the target height exceeds the current world's maximum height.
     *
     * @param target    The player to teleport
     * @param isNext    Teleport to next or previous world?
     * @param geoCoords The parsed latitude, longitude
     * @param mcCoords  The calculated Minecraft X/Y/Z coordinates
     * @param yOff      The configured Y-offset - used for calculating the new right height
     * @param worldName The name of the current world. Used for cross-world teleportation.
     * @param depth     Number of worlds already traversed, guards against misconfigured offsets.
     */
    private static void handleLinkedWorlds(Player target, boolean isNext, LatLng geoCoords, @NonNull Vector mcCoords, double yOff, String worldName, int depth) {
        String method = Terraplusminus.getPlugin(Terraplusminus.class).getConfig().getString(Properties.LINKED_WORLDS_METHOD, "");
        if (!Terraplusminus.getPlugin(Terraplusminus.class).getConfig().getBoolean(Properties.LINKED_WORLDS_ENABLED) ||
                !(method.equalsIgnoreCase(Properties.NonConfigurable.METHOD_SRV) || method.equalsIgnoreCase(Properties.NonConfigurable.METHOD_MV))) {
            target.sendMessage(Component.text(prefix).append(Component.text("These coordinates cannot be reached on this server.", NamedTextColor.RED)));
            return;
        }

        if (method.equalsIgnoreCase(Properties.NonConfigurable.METHOD_SRV)) {
            sendPluginMessageToBungeeBridge(isNext, target, geoCoords);
        } else if (method.equalsIgnoreCase(Properties.NonConfigurable.METHOD_MV)) {
            if (depth >= ConfigurationHelper.getWorlds().size()) {
                target.sendMessage(Component.text(prefix).append(Component.text("These coordinates cannot be reached on this server.", NamedTextColor.RED)));
                Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().warn("No suitable linked world found for {} at height {}, check the linked world offsets.", target.getName(), mcCoords.getY());
                return;
            }
            LinkedWorld linked = isNext ? ConfigurationHelper.getNextServerName(worldName) : ConfigurationHelper.getPreviousServerName(worldName);
            if (linked == null) {
                target.sendMessage(Component.text(prefix).append(Component.text("These coordinates cannot be reached on this server.", NamedTextColor.RED)));
                return;
            }
            World linkedWorld = Bukkit.getWorld(linked.getWorldName());
            if (linkedWorld == null) {
                target.sendMessage(Component.text(prefix).append(Component.text("This location is currently unavailable. Please try again later.", NamedTextColor.RED)));
                Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().warn("Linked world '{}' is not loaded, cannot teleport {}.", linked.getWorldName(), target.getName());
                return;
            }
            double newHeight = mcCoords.getY() - yOff + linked.getOffset() + 1;

            if (newHeight > linkedWorld.getMaxHeight()) {
                handleLinkedWorlds(target, true, geoCoords, new Vector(mcCoords.getX(), newHeight, mcCoords.getZ()), linked.getOffset(), linkedWorld.getName(), depth + 1);
                return;
            } else if (newHeight <= linkedWorld.getMinHeight()) {
                handleLinkedWorlds(target, false, geoCoords, new Vector(mcCoords.getX(), newHeight, mcCoords.getZ()), linked.getOffset(), linkedWorld.getName(), depth + 1);
                return;
            }

            // The destination chunk of a linked world is generated independently of the world checked in execute,
            // so the permission has to be verified again for the world the player actually ends up in
            if (!isPermittedToTeleport(target, linkedWorld, mcCoords.getX(), mcCoords.getZ())) return;

            target.sendMessage(prefix + "§7Teleporting to linked world...");
            target.teleportAsync(new Location(linkedWorld, mcCoords.getX(), newHeight, mcCoords.getZ(), target.getLocation().getYaw(), target.getLocation().getPitch()))
                    .thenAcceptAsync(success -> {
                        if (Boolean.TRUE.equals(success))
                            target.sendMessage(prefix + "§7Teleported to " + geoCoords.getLat() + ", " + geoCoords.getLng() + ", " + (mcCoords.getBlockY() - yOff) + ".");
                    });
        }
    }

    /**
     * Validates height bounds and teleports the player if within range.
     * <p>
     * Depending on the configuration it uses multiverse worlds or the configured server if the height limit is exceeded.
     *
     * @param target    The player to teleport
     * @param tpWorld   The target world
     * @param mcCoords  The calculated Minecraft X/Y/Z coordinates
     * @param geoCoords The geo coordinates (for message display)
     * @param yOffset   The configured terrain offset
     */
    private static void finalizeTeleport(@NonNull Player target, @NonNull World tpWorld, @NonNull Vector mcCoords, LatLng geoCoords, int yOffset) {

        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Current world max height: {}, min height: {}, requested height: {}", tpWorld.getMaxHeight(), tpWorld.getMinHeight(), mcCoords.getBlockY());

        if (mcCoords.getBlockY() > tpWorld.getMaxHeight()) {
            handleLinkedWorlds(target, true, geoCoords, mcCoords, yOffset);
            return;
        } else if (mcCoords.getBlockY() <= tpWorld.getMinHeight()) {
            handleLinkedWorlds(target, false, geoCoords, mcCoords, yOffset);
            return;
        }

        Location location = new Location(tpWorld,
                mcCoords.getX(),
                mcCoords.getBlockY(),
                mcCoords.getZ(),
                target.getLocation().getYaw(),
                target.getLocation().getPitch());

        target.teleportAsync(location, PlayerTeleportEvent.TeleportCause.COMMAND);
        target.sendMessage(Component.text(prefix).append(Component.text("Teleported to " + geoCoords.getLat() + ", " + geoCoords.getLng() + ", " + (mcCoords.getBlockY() - yOffset) + ".", NamedTextColor.GRAY)));
    }

    private static boolean getHeightFromMapsAndTeleportIfThere(@NonNull Player target, World tpWorld, LatLongHeight latLngHeight, int yOffset, double x, double z) {
        var worlds = ConfigurationHelper.getWorlds();
        for (var world : worlds) {
            if (world.getWorldName().equalsIgnoreCase(tpWorld.getName())) {
                World linkedWorld = Bukkit.getWorld(world.getWorldName());
                if (linkedWorld == null) {
                    target.sendMessage(Component.text(prefix).append(Component.text("This location is currently unavailable. Please try again later.", NamedTextColor.RED)));
                    return false;
                }
                if (!linkedWorld.isChunkGenerated(ChunkPos.blockToCube((int) Math.round(x)), ChunkPos.blockToCube((int) Math.round(z))))
                    continue;

                Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Chunk is already generated, fetching height from Heightmap...");

                int highestBlockY = tpWorld.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z));
                if (highestBlockY >= tpWorld.getMaxHeight() - 1 || highestBlockY <= tpWorld.getMinHeight())
                    return false;

                finalizeTeleport(target,
                        linkedWorld,
                        new Vector(x, highestBlockY + 1d, z),
                        latLngHeight.latLng(),
                        yOffset);
                return true;
            }
        }
        return false;
    }
    // </editor-fold>

    // <editor-fold desc="Messaging">
    private static int sendUsageMessage(@NonNull CommandContext<CommandSourceStack> ctx) {
        sendUsageMessage(ctx.getSource().getSender());
        return Command.SINGLE_SUCCESS;
    }

    private static void sendUsageMessage(@NonNull CommandSender sender) {
        sender.sendMessage(Component.text(prefix).append(Component.text("""
                Invalid coordinates or command usage!
                Usage: /tpll <latitude> <longitude> [height]
                       /tpll -p <player/@selector> <latitude> <longitude> [height]""", NamedTextColor.GRAY)));
    }

    /**
     * Sends a plugin message to the Proxy bridge for cross-server teleportation.
     * <p>
     * Used when the target height is outside the current world's bounds and the server
     * is configured to use Proxy for linked worlds.
     *
     * @param isNextServer {@code true} to teleport to a higher world, {@code false} for lower
     * @param player       The player to teleport
     * @param geoCoords    The geo coordinates
     */
    private static void sendPluginMessageToBungeeBridge(boolean isNextServer, @NonNull Player player,
                                                        LatLng geoCoords) {
        Terraplusminus plugin = (Terraplusminus) JavaPlugin.getProvidingPlugin(Terraplusminus.class);
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF(player.getUniqueId().toString());
        LinkedWorld server;
        if (isNextServer) {
            server = ConfigurationHelper.getNextServerName(plugin.getRegisteredServerName());
        } else {
            server = ConfigurationHelper.getPreviousServerName(plugin.getRegisteredServerName());
        }

        if (server != null) {
            out.writeUTF(server.getWorldName() + ", " + server.getOffset());
        } else {
            player.sendMessage(Component.text(prefix).append(Component.text("This location is currently unavailable. Please try again later.", NamedTextColor.RED)));
            Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().warn("No linked server found for {} from '{}', check the linked worlds configuration.", player.getName(), plugin.getRegisteredServerName());
            return;
        }
        out.writeUTF(geoCoords.getLat() + ", " + geoCoords.getLng());
        player.sendPluginMessage(plugin, Properties.NonConfigurable.CROSS_TELEPORTATION_CHANNEL, out.toByteArray());

        player.sendMessage(Component.text(prefix).append(Component.text("Teleporting to linked server...", NamedTextColor.GRAY)));
    }
    // </editor-fold>

    // <editor-fold desc="Command Registration">

    /**
     * Creates and returns the Brigadier command node for the /tpll command.
     * <p>
     * This method sets up the command structure with:
     * <ul>
     *     <li>Player selector argument for force-teleporting others</li>
     *     <li>Latitude/longitude/height arguments</li>
     *     <li>Permission checks for each command branch</li>
     * </ul>
     *
     * @return The configured {@link LiteralCommandNode} for registration
     */
    public static LiteralCommandNode<CommandSourceStack> create() {
        prefix = Terraplusminus.getPlugin(Terraplusminus.class).getConfig().getString(Properties.CHAT_PREFIX);

        // Structure:
        // /tpll <coords>                       -> self teleport
        // /tpll -p <players> <coords>          -> force teleport (uses Brigadier player selector)
        //
        // Using a literal "-p" prefix avoids Brigadier trying to parse coordinates as player selectors.
        // This is the cleanest solution that works reliably with Brigadier.
        return Commands.literal("tpll")
                .then(Commands.literal("-p")
                        .requires(source -> Permission.FORCETPLL_CMD.isGrantedTo(source.getSender()))
                        .then(Commands.argument("players", ArgumentTypes.players())
                                .then(Commands.argument(LAT_LON_HEIGHT, StringArgumentType.greedyString())
                                        .executes(TpllCommand::executeTarget)
                                        .requires(TpllCommand::isPermittedTarget))))
                .then(Commands.argument(LAT_LON_HEIGHT, StringArgumentType.greedyString())
                        .requires(TpllCommand::isPermitted)
                        .executes(TpllCommand::executeDirect))
                .requires(TpllCommand::isPermitted)
                .executes(TpllCommand::sendUsageMessage)
                .build();
    }

    /**
     * Executes the /tpll command for targeted players.
     * <p>
     * This method is used when an admin force-teleports other players.
     *
     * @param ctx The Brigadier command context
     * @return {@link Command#SINGLE_SUCCESS}
     * @throws CommandSyntaxException If player selector resolution fails
     */
    private static int executeTarget(@NonNull CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("executeTarget called - force teleport branch");
        final PlayerSelectorArgumentResolver targetResolver = ctx.getArgument("players", PlayerSelectorArgumentResolver.class);
        final List<Player> targets = targetResolver.resolve(ctx.getSource());
        final String latLonHeight = ctx.getArgument(LAT_LON_HEIGHT, String.class);
        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Targets: {}, coords: '{}'", targets.size(), latLonHeight);

        CommandSender sender = ctx.getSource().getSender();
        for (final Player target : targets) {
            execute(sender, target, latLonHeight);
        }
        sender.sendMessage(prefix + "§7Executed tpll for " + targets.size() + " player(s).");
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Executes self-teleport using coordinates only.
     */
    private static int executeDirect(@NonNull CommandContext<CommandSourceStack> ctx) {
        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("executeDirect called - self teleport branch");
        final String latLonHeight = ctx.getArgument(LAT_LON_HEIGHT, String.class);
        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("coords: '{}'", latLonHeight);

        if (ctx.getSource().getExecutor() instanceof Player player) {
            execute(ctx.getSource().getSender(), player, latLonHeight);
        }
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Checks for {@code t+-.forcetpll} or {@code t+-.tpll} (if self-teleporting).
     */
    private static boolean isPermitted(@NonNull CommandSourceStack source) {
        return Permission.FORCETPLL_CMD.isGrantedTo(source.getSender()) ||
                (source.getSender() == source.getExecutor() && Permission.TPLL_CMD.isGrantedTo(source.getSender()));
    }

    /**
     * Checks for {@code t+-.forcetpll} permission.
     */
    private static boolean isPermittedTarget(@NonNull CommandSourceStack commandSourceStack) {
        return Permission.FORCETPLL_CMD.isGrantedTo(commandSourceStack.getSender());
    }
    // </editor-fold>

    // <editor-fold desc="Argument Parsing">

    /**
     * Parses the raw command arguments into latitude, longitude, and optional height.
     * <p>
     * This method handles multiple input formats:
     * <ul>
     *     <li>{@code <lat> <lon>} - Basic coordinates</li>
     *     <li>{@code <lat> <lon> <height>} - Coordinates with explicit height</li>
     *     <li>{@code <player> <lat> <lon> [height]} - With player prefix (handled elsewhere)</li>
     * </ul>
     *
     * @param args The raw argument string to parse
     * @return A {@link LatLongHeight} record containing parsed coordinates and height
     */
    @Contract("_ -> new")
    private static @NonNull LatLongHeight parseArguments(String args) {
        Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("parseArguments input: '{}'", args);

        String[] argsArray = args.split(" ");

        // Try parsing coordinates with height at the end (need at least 3 parts: lat, lon, height)
        if (argsArray.length >= 3) {
            String possibleHeight = argsArray[argsArray.length - 1];
            Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Possible height: '{}'", possibleHeight);
            Double parsedHeight = tryParseDouble(possibleHeight);
            Terraplusminus.getPlugin(Terraplusminus.class).getComponentLogger().debug("Parsed height: {}", parsedHeight);
            if (parsedHeight != null) {
                LatLng latLng = CoordinateParseUtils.parseVerbatimCoordinates(String.join(" ", inverseSelectArray(argsArray, argsArray.length - 1)));
                if (latLng != null) {
                    return new LatLongHeight(latLng, parsedHeight);
                }
            }
        }

        // Try parsing the full string as coordinates (no height specified)
        LatLng latLng = CoordinateParseUtils.parseVerbatimCoordinates(args);
        if (latLng != null) {
            return new LatLongHeight(latLng, null);
        }

        return new LatLongHeight(null, null);
    }

    /**
     * Tries to parse a string as a double, returns null if parsing fails.
     */
    @Contract(pure = true)
    private static @Nullable Double tryParseDouble(String value) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException _) {
            return null;
        }
    }

    /**
     * Gets all objects in a string array under a given index
     * Example: {@code inverseSelectArray(["a", "b", "c"], 2)} → {@code ["a", "b"]}
     *
     * @param args    Initial array
     * @param toIndex Starting index
     * @return Selected array
     */
    private static String @NonNull [] inverseSelectArray(String[] args, int toIndex) {
        List<String> array = new ArrayList<>(Arrays.asList(args).subList(0, toIndex));
        return array.toArray(String[]::new);
    }
    // </editor-fold>

    // <editor-fold desc="Inner Classes">

    /**
     * Parsed coordinates with optional height.
     */
    private record LatLongHeight(LatLng latLng, Double height) {
    }
    // </editor-fold>
}
