package mt.vault.bukkit;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class PlatformUtil {

    private static final boolean FOLIA;

    static {
        boolean detected;
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            detected = true;
        } catch (ClassNotFoundException e) {
            detected = false;
        }
        FOLIA = detected;
    }

    public static boolean isFolia() {
        return FOLIA;
    }

    public static void runAsync(Plugin plugin, Runnable task) {
        if (FOLIA) {
            try {
                Method getAsyncScheduler = Bukkit.class.getMethod("getAsyncScheduler");
                Object scheduler = getAsyncScheduler.invoke(null);
                Consumer<Object> consumer = scheduledTask -> task.run();
                Method runNow = scheduler.getClass().getMethod("runNow", Plugin.class, Consumer.class);
                runNow.invoke(scheduler, plugin, consumer);
                return;
            } catch (Exception e) {
                plugin.getLogger().severe("Ошибка запуска асинхронной задачи Folia: " + e.getMessage());
            }
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    public static void runSync(Plugin plugin, Runnable task) {
        if (FOLIA) {
            try {
                Method getGlobalScheduler = Bukkit.class.getMethod("getGlobalRegionScheduler");
                Object scheduler = getGlobalScheduler.invoke(null);
                Consumer<Object> consumer = scheduledTask -> task.run();
                Method run = scheduler.getClass().getMethod("run", Plugin.class, Consumer.class);
                run.invoke(scheduler, plugin, consumer);
                return;
            } catch (Exception e) {
                plugin.getLogger().severe("Ошибка запуска синхронной задачи Folia: " + e.getMessage());
            }
        }
        Bukkit.getScheduler().runTask(plugin, task);
    }

    /**
     * Запускает повторяющуюся асинхронную задачу (поддерживает и Folia, и Bukkit/Paper).
     * Возвращает Runnable для отмены задачи.
     */
    public static Runnable runAsyncTimer(Plugin plugin, Runnable task, long initialDelay, long period, TimeUnit unit) {
        if (FOLIA) {
            try {
                Method getAsyncScheduler = Bukkit.class.getMethod("getAsyncScheduler");
                Object scheduler = getAsyncScheduler.invoke(null);
                Consumer<Object> consumer = scheduledTask -> task.run();
                Method runAtFixedRate = scheduler.getClass().getMethod(
                        "runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class, TimeUnit.class
                );
                Object scheduledTask = runAtFixedRate.invoke(scheduler, plugin, consumer, initialDelay, period, unit);
                if (scheduledTask != null) {
                    Method cancelMethod = scheduledTask.getClass().getMethod("cancel");
                    return () -> {
                        try {
                            cancelMethod.invoke(scheduledTask);
                        } catch (Exception ignored) {
                        }
                    };
                }
                return () -> {};
            } catch (Exception e) {
                plugin.getLogger().severe("Ошибка запуска таймера Folia: " + e.getMessage());
            }
        }

        long initialTicks = Math.max(1L, unit.toSeconds(initialDelay) * 20L);
        long periodTicks = Math.max(1L, unit.toSeconds(period) * 20L);
        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, initialTicks, periodTicks);
        return bukkitTask::cancel;
    }
}
