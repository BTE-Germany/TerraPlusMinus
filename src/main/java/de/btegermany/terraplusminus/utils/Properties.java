package de.btegermany.terraplusminus.utils;

import lombok.experimental.UtilityClass;

@UtilityClass
public class Properties {

    public static final String CHAT_PREFIX = "prefix";
    public static final String HEIGHT_DATAPACK = "height_datapack";
    private static final String OFFSET_PREFIX = "terrain_offset.";
    public static final String X_OFFSET = OFFSET_PREFIX + "x";
    public static final String Y_OFFSET = OFFSET_PREFIX + "y";
    public static final String Z_OFFSET = OFFSET_PREFIX + "z";
    public static final String MIN_LAT = "min_latitude";
    public static final String MAX_LAT = "max_latitude";
    public static final String MIN_LON = "min_longitude";
    public static final String MAX_LON = "max_longitude";
    public static final String LINKED_WORLDS_ENABLED = "linked_worlds.enabled";
    public static final String LINKED_WORLDS_METHOD = "linked_worlds.method";
    public static final String PASSTHROUGH_TPLL = "passthrough_tpll";
    public static final String ACTIONBAR_HEIGHT = "height_in_actionbar";
    public static final String GENERATE_TREES = "generate_trees";
    public static final String SURFACE_MATERIAL = "surface_material";

    /**
     * Configuration key for what material to replace bricks with when generating surface osm features.
     *
     * @deprecated end-users should edit osm.json5 instead of using this
     */
    @Deprecated
    public static final String BUILDING_OUTLINES_MATERIAL = "building_outlines_material";

    /**
     * Configuration key for what material to replace gray concrete with when generating surface osm features.
     *
     * @deprecated end-users should edit osm.json5 instead of using this
     */
    @Deprecated
    public static final String ROAD_MATERIAL = "road_material";

    /**
     * Configuration key for what material to replace grass paths with when generating surface osm features.
     *
     * @deprecated end-users should edit osm.json5 instead of using this
     */
    @Deprecated
    public static final String PATH_MATERIAL = "path_material";
    public static final String USE_LEGACY_BIOME_DATASET = "biomes.legacy_dataset";
    public static final String REDUCED_CONSOLE_MSG = "reduced_console_messages";

    public class NonConfigurable {
        public static final String METHOD_MV = "MULTIVERSE";
        public static final String METHOD_SRV = "SERVER";
        public static final String CROSS_TELEPORTATION_CHANNEL = "terraplusminus:teleportbridge";
        public static final String PERMISSION_PREFIX = "t+-.";
    }

}
