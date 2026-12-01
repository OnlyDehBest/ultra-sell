package it.onlynelchilling.ultrasell.hooks;

import com.github.retrooper.packetevents.PacketEvents;
import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.listeners.packet.WorthLoreListener;

public final class PacketEventsHook {

    public record Registration(Runnable rebuild, Runnable unregister) {}

    private PacketEventsHook() {}

    public static Registration registerListener(UltraSell plugin) {
        WorthLoreListener listener = new WorthLoreListener(plugin);
        PacketEvents.getAPI().getEventManager().registerListener(listener);
        return new Registration(listener::rebuildPriceCache, () -> unregister(listener));
    }

    public static Runnable register(UltraSell plugin) {
        return registerListener(plugin).rebuild();
    }

    private static void unregister(WorthLoreListener listener) {
        listener.unregisterBukkitListener();
        PacketEvents.getAPI().getEventManager().unregisterListener(listener);
    }
}
