package it.onlynelchilling.ultrasell.message;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.config.ConfigType;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.Map;

public final class MessageManager {

    private volatile Map<String, String> messages = Map.of();

    public MessageManager(UltraSell plugin) {
        load();
    }

    public void load() {
        FileConfiguration c = ConfigType.MESSAGES.getConfig();
        Map<String, String> loaded = new HashMap<>();
        for (String key : c.getKeys(true))
            if (c.isString(key)) loaded.put(key, c.getString(key));
        messages = Map.copyOf(loaded);
    }

    public void reload() {
        load();
    }

    public String get(String key) {
        return messages.getOrDefault(key, "");
    }

    public String get(String key, Object... repl) {
        String m = get(key);
        for (int i = 0; i < repl.length - 1; i += 2)
            m = m.replace(String.valueOf(repl[i]), String.valueOf(repl[i + 1]));
        return m;
    }

    public boolean has(String key) {
        return messages.containsKey(key);
    }
}
