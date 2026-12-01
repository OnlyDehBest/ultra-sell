package it.onlynelchilling.ultrasell.database;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.regex.Pattern;

public record DatabaseSettings(String type, String table, String host, int port, String name,
                               String file, String user, String password, int poolSize) {

    public static final String DEFAULT_TABLE = "ultrasell_stats";

    private static final Pattern VALID_TABLE = Pattern.compile("[A-Za-z0-9_]{1,64}");

    public static DatabaseSettings from(FileConfiguration config) {
        return new DatabaseSettings(
                config.getString("database.type"),
                config.getString("database.table", DEFAULT_TABLE),
                config.getString("database.host"),
                config.getInt("database.port"),
                config.getString("database.name"),
                config.getString("database.file"),
                config.getString("database.user"),
                config.getString("database.password"),
                config.getInt("database.pool-size"));
    }

    public boolean hasValidTable() {
        return table != null && VALID_TABLE.matcher(table).matches();
    }

    public String safeTable() {
        return hasValidTable() ? table : DEFAULT_TABLE;
    }
}
