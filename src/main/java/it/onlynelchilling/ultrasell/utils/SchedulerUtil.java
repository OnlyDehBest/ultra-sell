package it.onlynelchilling.ultrasell.utils;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.function.Consumer;

public final class SchedulerUtil {

    private static final boolean FOLIA;
    private static final MethodHandle GET_ASYNC_SCHEDULER;
    private static final MethodHandle ASYNC_RUN_NOW;
    private static final MethodHandle GET_GLOBAL_SCHEDULER;
    private static final MethodHandle GLOBAL_RUN;
    private static final MethodHandle GLOBAL_RUN_AT_FIXED_RATE;
    private static final MethodHandle ENTITY_GET_SCHEDULER;
    private static final MethodHandle ENTITY_RUN;
    private static final MethodHandle ENTITY_RUN_DELAYED;
    private static final MethodHandle SCHEDULED_TASK_CANCEL;

    static {
        boolean folia;
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            folia = true;
        } catch (ClassNotFoundException e) {
            folia = false;
        }

        MethodHandle getAsyncScheduler = null;
        MethodHandle asyncRunNow = null;
        MethodHandle getGlobalScheduler = null;
        MethodHandle globalRun = null;
        MethodHandle globalRunAtFixedRate = null;
        MethodHandle entityGetScheduler = null;
        MethodHandle entityRun = null;
        MethodHandle entityRunDelayed = null;
        MethodHandle scheduledTaskCancel = null;

        if (folia) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                Class<?> asyncScheduler = Class.forName("io.papermc.paper.threadedregions.scheduler.AsyncScheduler");
                Class<?> globalScheduler = Class.forName("io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler");
                Class<?> entityScheduler = Class.forName("io.papermc.paper.threadedregions.scheduler.EntityScheduler");
                Class<?> scheduledTask = Class.forName("io.papermc.paper.threadedregions.scheduler.ScheduledTask");
                Class<?> serverClass = Bukkit.getServer().getClass();

                getAsyncScheduler = lookup.findVirtual(serverClass, "getAsyncScheduler", MethodType.methodType(asyncScheduler));
                asyncRunNow = lookup.findVirtual(asyncScheduler, "runNow", MethodType.methodType(scheduledTask, Plugin.class, Consumer.class));
                getGlobalScheduler = lookup.findVirtual(serverClass, "getGlobalRegionScheduler", MethodType.methodType(globalScheduler));
                globalRun = lookup.findVirtual(globalScheduler, "run", MethodType.methodType(scheduledTask, Plugin.class, Consumer.class));
                globalRunAtFixedRate = lookup.findVirtual(globalScheduler, "runAtFixedRate", MethodType.methodType(scheduledTask, Plugin.class, Consumer.class, long.class, long.class));
                entityGetScheduler = lookup.findVirtual(Entity.class, "getScheduler", MethodType.methodType(entityScheduler));
                entityRun = lookup.findVirtual(entityScheduler, "run", MethodType.methodType(scheduledTask, Plugin.class, Consumer.class, Runnable.class));
                entityRunDelayed = lookup.findVirtual(entityScheduler, "runDelayed", MethodType.methodType(scheduledTask, Plugin.class, Consumer.class, Runnable.class, long.class));
                Method cancel = scheduledTask.getMethod("cancel");
                scheduledTaskCancel = lookup.unreflect(cancel);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to init Folia scheduler handles", e);
            }
        }

        FOLIA = folia;
        GET_ASYNC_SCHEDULER = getAsyncScheduler;
        ASYNC_RUN_NOW = asyncRunNow;
        GET_GLOBAL_SCHEDULER = getGlobalScheduler;
        GLOBAL_RUN = globalRun;
        GLOBAL_RUN_AT_FIXED_RATE = globalRunAtFixedRate;
        ENTITY_GET_SCHEDULER = entityGetScheduler;
        ENTITY_RUN = entityRun;
        ENTITY_RUN_DELAYED = entityRunDelayed;
        SCHEDULED_TASK_CANCEL = scheduledTaskCancel;
    }

    private SchedulerUtil() {}

    public static boolean isFolia() {
        return FOLIA;
    }

    public static void runAsync(Plugin plugin, Runnable task) {
        if (FOLIA) {
            try {
                Object scheduler = GET_ASYNC_SCHEDULER.invoke(Bukkit.getServer());
                ASYNC_RUN_NOW.invoke(scheduler, plugin, (Consumer<?>) t -> task.run());
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        } else {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        }
    }

    public static void runSync(Plugin plugin, Runnable task) {
        if (FOLIA) {
            try {
                Object scheduler = GET_GLOBAL_SCHEDULER.invoke(Bukkit.getServer());
                GLOBAL_RUN.invoke(scheduler, plugin, (Consumer<?>) t -> task.run());
            } catch (Throwable e) {
                throw new RuntimeException("Failed to execute sync task", e);
            }
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    public static void runForEntity(Plugin plugin, Entity entity, Runnable task, Runnable retired) {
        if (FOLIA) {
            try {
                Object scheduler = ENTITY_GET_SCHEDULER.invoke(entity);
                ENTITY_RUN.invoke(scheduler, plugin, (Consumer<?>) t -> task.run(), retired);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    public static Runnable runGlobalRepeating(Plugin plugin, Runnable task, long delayTicks, long periodTicks) {
        long d = Math.max(1L, delayTicks);
        long p = Math.max(1L, periodTicks);
        if (FOLIA) {
            try {
                Object scheduler = GET_GLOBAL_SCHEDULER.invoke(Bukkit.getServer());
                Object scheduled = GLOBAL_RUN_AT_FIXED_RATE.invoke(scheduler, plugin, (Consumer<?>) t -> task.run(), d, p);
                return () -> {
                    try {
                        SCHEDULED_TASK_CANCEL.invoke(scheduled);
                    } catch (Throwable ignored) {
                    }
                };
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
        BukkitTask scheduled = Bukkit.getScheduler().runTaskTimer(plugin, task, d, p);
        return scheduled::cancel;
    }

    public static void runForEntityLater(Plugin plugin, Entity entity, Runnable task, Runnable retired, long delayTicks) {
        if (FOLIA) {
            try {
                Object scheduler = ENTITY_GET_SCHEDULER.invoke(entity);
                ENTITY_RUN_DELAYED.invoke(scheduler, plugin, (Consumer<?>) t -> task.run(), retired, delayTicks);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, task, delayTicks);
        }
    }
}
