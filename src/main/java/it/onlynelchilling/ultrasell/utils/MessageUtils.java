package it.onlynelchilling.ultrasell.utils;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.message.MessageManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

import java.util.regex.Pattern;

public final class MessageUtils {

    private static final Pattern HEX_PATTERN = Pattern.compile("(?<!\\\\)&#([A-Fa-f0-9]{6})");
    private static final Pattern BUNGEE_HEX_PATTERN = Pattern.compile("(?<!\\\\)&x((?:&[A-Fa-f0-9]){6})");

    private static final String COLOR_CODES = "0123456789abcdef";
    private static final String[] COLOR_TAGS = {
            "<black>", "<dark_blue>", "<dark_green>", "<dark_aqua>",
            "<dark_red>", "<dark_purple>", "<gold>", "<gray>",
            "<dark_gray>", "<blue>", "<green>", "<aqua>",
            "<red>", "<light_purple>", "<yellow>", "<white>"
    };

    private static final String DECORATION_CODES = "lonmk";
    private static final String[] DECORATION_OPEN_TAGS = {
            "<bold>", "<italic>", "<underlined>", "<strikethrough>", "<obfuscated>"
    };
    private static final String[] DECORATION_CLOSE_TAGS = {
            "</bold>", "</italic>", "</underlined>", "</strikethrough>", "</obfuscated>"
    };

    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
            .character('§')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private record PrefixEntry(String raw, Component component) {}

    private final UltraSell plugin;
    private final MiniMessage miniMessage;

    private volatile PrefixEntry prefixEntry = new PrefixEntry("", Component.empty());

    public MessageUtils(UltraSell plugin) {
        this.plugin = plugin;
        this.miniMessage = MiniMessage.miniMessage();
    }

    public Component deserialize(String text) {
        if (text == null || text.isEmpty()) return Component.empty();

        return parse(text);
    }

    public String escape(String input) {
        if (input == null || input.isEmpty()) return "";
        return miniMessage.escapeTags(input).replace("&", "\\&").replace("§", "\\&");
    }

    private Component parse(String text) {
        String normalized = text.indexOf('§') >= 0 ? text.replace('§', '&') : text;
        if (normalized.indexOf('&') < 0) return miniMessage.deserialize(normalized);

        normalized = BUNGEE_HEX_PATTERN.matcher(normalized)
                .replaceAll(match -> "<color:#" + match.group(1).replace("&", "") + ">");
        normalized = HEX_PATTERN.matcher(normalized).replaceAll("<color:#$1>");

        return miniMessage.deserialize(convertLegacyCodes(normalized));
    }

    private String convertLegacyCodes(String text) {
        int length = text.length();
        StringBuilder out = new StringBuilder(length + 16);
        int openDecorations = 0;

        for (int i = 0; i < length; i++) {
            char ch = text.charAt(i);

            if (ch == '\\' && i + 1 < length && text.charAt(i + 1) == '&') {
                out.append('&');
                i++;
                continue;
            }

            if (ch == '&' && i + 1 < length) {
                char code = Character.toLowerCase(text.charAt(i + 1));

                int color = COLOR_CODES.indexOf(code);
                if (color >= 0) {
                    openDecorations = closeDecorations(out, openDecorations);
                    out.append(COLOR_TAGS[color]);
                    i++;
                    continue;
                }

                int decoration = DECORATION_CODES.indexOf(code);
                if (decoration >= 0) {
                    out.append(DECORATION_OPEN_TAGS[decoration]);
                    openDecorations |= 1 << decoration;
                    i++;
                    continue;
                }

                if (code == 'r') {
                    openDecorations = closeDecorations(out, openDecorations);
                    out.append("<reset>");
                    i++;
                    continue;
                }
            }

            out.append(ch);
        }

        return out.toString();
    }

    private int closeDecorations(StringBuilder out, int openDecorations) {
        for (int decoration = DECORATION_CLOSE_TAGS.length - 1; decoration >= 0; decoration--) {
            if ((openDecorations & (1 << decoration)) != 0) out.append(DECORATION_CLOSE_TAGS[decoration]);
        }
        return 0;
    }

    public String toLegacy(String text) {
        Component wrapped = Component.empty()
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false)
                .append(deserialize(text));
        return LEGACY_SERIALIZER.serialize(wrapped);
    }

    public void send(Player player, String path, Object... replacements) {
        MessageManager mm = plugin.getMessageManager();
        String raw = mm.get(path, replacements);
        Component message = deserialize(raw);

        Component combined = Component.empty()
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false)
                .append(prefix(mm))
                .append(message);

        NMSUtil.sendMessage(player, combined);
    }

    private Component prefix(MessageManager mm) {
        String raw = mm.get("prefix");
        PrefixEntry current = prefixEntry;
        if (current.raw().equals(raw)) return current.component();
        PrefixEntry refreshed = new PrefixEntry(raw, deserialize(raw));
        prefixEntry = refreshed;
        return refreshed.component();
    }

    public void sendActionBar(Player player, String path, Object... replacements) {
        String raw = plugin.getMessageManager().get(path, replacements);
        Component component = Component.empty()
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false)
                .append(deserialize(raw));

        NMSUtil.sendActionBar(player, component);
    }
}
