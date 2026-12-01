package it.onlynelchilling.ultrasell.utils;

import com.cryptomorin.xseries.reflection.minecraft.MinecraftConnection;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

public final class NMSUtil {

    private static volatile boolean initialized;
    private static volatile Constructor<?> systemChatCtor;
    private static volatile Method fromJsonMethod;
    private static volatile Object registryAccess;

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('§')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private NMSUtil() {}

    public static void init() {
        try {
            Class<?> componentClass = Class.forName("net.minecraft.network.chat.Component");
            Class<?> packetClass = Class.forName("net.minecraft.network.protocol.game.ClientboundSystemChatPacket");

            systemChatCtor = packetClass.getConstructor(componentClass, boolean.class);
            registryAccess = resolveRegistryAccess();
            fromJsonMethod = resolveFromJson(componentClass);

            initialized = true;
        } catch (Exception ignored) {
            initialized = false;
        }
    }

    private static Object resolveRegistryAccess() throws Exception {
        Object server = Bukkit.getServer();
        Object minecraft = server.getClass().getMethod("getServer").invoke(server);

        for (String name : new String[]{"registryAccess", "getRegistryAccess"}) {
            try {
                return minecraft.getClass().getMethod(name).invoke(minecraft);
            } catch (NoSuchMethodException ignored) {}
        }

        throw new RuntimeException("RegistryAccess method not found");
    }

    private static Method resolveFromJson(Class<?> componentClass) throws Exception {
        Class<?> serializer = Class.forName("net.minecraft.network.chat.Component$Serializer");

        for (Method method : serializer.getMethods()) {
            if (!Modifier.isStatic(method.getModifiers())) continue;
            if (method.getParameterCount() != 2) continue;
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters[0] != String.class || !parameters[1].isInstance(registryAccess)) continue;
            if (!componentClass.isAssignableFrom(method.getReturnType())) continue;
            return method;
        }
        throw new RuntimeException("Component.Serializer fromJson not found");
    }

    public static void sendMessage(Player player, Component component) {
        send(player, component, false);
    }

    public static void sendActionBar(Player player, Component component) {
        send(player, component, true);
    }

    private static void send(Player player, Component component, boolean overlay) {
        if (player instanceof Audience audience) {
            if (overlay) {
                audience.sendActionBar(component);
            } else {
                audience.sendMessage(component);
            }
            return;
        }

        if (!initialized) {
            fallback(player, component, overlay);
            return;
        }

        try {
            String json = GsonComponentSerializer.gson().serialize(component);
            Object nmsComponent = fromJsonMethod.invoke(null, json, registryAccess);
            Object packet = systemChatCtor.newInstance(nmsComponent, overlay);

            MinecraftConnection.sendPacket(player, packet);
        } catch (Exception e) {
            fallback(player, component, overlay);
        }
    }

    @SuppressWarnings("deprecation")
    private static void fallback(Player player, Component component, boolean overlay) {
        String legacy = LEGACY.serialize(component);

        if (overlay) {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(legacy));
        } else {
            player.sendMessage(legacy);
        }
    }
}
