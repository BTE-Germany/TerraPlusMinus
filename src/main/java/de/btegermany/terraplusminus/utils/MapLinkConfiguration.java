package de.btegermany.terraplusminus.utils;

import com.alpsbte.alpslib.utils.MapLinkEntryConfig;
import com.alpsbte.alpslib.utils.MapLinksConfig;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NonNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@UtilityClass
public final class MapLinkConfiguration {
    @Contract("_ -> new")
    public static @NonNull MapLinksConfig fromEntries(@NonNull List<Map<?, ?>> entries) {
        Map<String, MapLinkEntryConfig> links = new LinkedHashMap<>();
        for (Map<?, ?> entry : entries) {
            Object id = entry.get("id");
            if (!(id instanceof String key) || key.isBlank()) continue;

            Object name = entry.get("name");
            Object url = entry.get("url");
            Object enabled = entry.get("enabled");
            links.put(key, new MapLinkEntryConfig(key, name instanceof String nameString ? nameString : null,
                    url instanceof String urlStr ? urlStr : null, enabled instanceof Boolean enabledBool ? enabledBool : null));
        }
        return new MapLinksConfig(links);
    }
}