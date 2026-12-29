package mt.bridge;

import com.ghostchu.quickshop.api.QuickShopAPI;
import mt.vault.api.VaultMT;
import mt.vault.bukkit.PlatformUtil;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.lang.reflect.Method;
import java.util.function.Consumer;

public class VaultMTHikariBridge extends JavaPlugin implements Listener {

    private HikariEconomyAdapter adapter;

    @Override
    public void onEnable() {
        getLogger().info("Инициализация моста VaultMT <-> QuickShop-Hikari...");

        if (!VaultMT.hasProvider()) {
            getLogger().severe("Ядро VaultMT не найдено или не инициализировано! Отключаем мост.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // Адаптер динамически обращается к VaultMT.getProvider(), поэтому переживает /emt reload
        this.adapter = new HikariEconomyAdapter();

        if (!registerAdapter(true)) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        getServer().getPluginManager().registerEvents(this, this);

        // QuickShop-Hikari откладывает economyLoader::load на 1 тик после своего onEnable(),
        // и при economy-type: 0 может перезаписать выбранный провайдер на Vault.
        // Повторно активируем VaultMT через 2 тика (безопасно для Paper и Folia).
        scheduleDelayedSync(() -> registerAdapter(false), 2L);

        checkQuickShopEconomyType();
    }

    @Override
    public void onDisable() {
        getLogger().info("Мост VaultMT <-> QuickShop-Hikari выключен.");
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if ("QuickShop-Hikari".equalsIgnoreCase(event.getPlugin().getName())) {
            scheduleDelayedSync(() -> registerAdapter(true), 2L);
        }
    }

    private boolean registerAdapter(boolean logSuccess) {
        try {
            QuickShopAPI api = QuickShopAPI.getInstance();
            if (api == null || api.getEconomyManager() == null) {
                return false;
            }
            api.getEconomyManager().provider(adapter);
            api.getEconomyManager().useProvider(adapter.name());
            if (logSuccess) {
                getLogger().info("Мост успешно установлен! Магазины QuickShop-Hikari подключены к VaultMT.");
            }
            return true;
        } catch (Exception e) {
            getLogger().severe("Критическая ошибка при регистрации экономики в QuickShop-Hikari!");
            e.printStackTrace();
            return false;
        }
    }

    private void checkQuickShopEconomyType() {
        try {
            Plugin qsPlugin = Bukkit.getPluginManager().getPlugin("QuickShop-Hikari");
            if (qsPlugin == null) return;

            FileConfiguration qsConfig = qsPlugin.getConfig();
            if (qsConfig == null) {
                File configFile = new File(qsPlugin.getDataFolder(), "config.yml");
                if (!configFile.exists()) return;
                qsConfig = YamlConfiguration.loadConfiguration(configFile);
            }

            int economyType = qsConfig.getInt("economy-type", 0);
            Plugin vaultPlugin = Bukkit.getPluginManager().getPlugin("Vault");
            if (economyType == 0 && vaultPlugin == null) {
                getLogger().warning("В QuickShop-Hikari включён economy-type: 0 (поиск Vault), но плагин Vault не установлен.");
                getLogger().warning("Чтобы QuickShop-Hikari не создавал ошибку запуска, укажите 'economy-type: -1' в plugins/QuickShop-Hikari/config.yml и перезапустите сервер.");
            }
        } catch (Throwable t) {
            getLogger().warning("Не удалось проверить economy-type в QuickShop-Hikari: " + t.getMessage());
        }
    }

    private void scheduleDelayedSync(Runnable task, long delayTicks) {
        if (PlatformUtil.isFolia()) {
            try {
                Method getGlobalScheduler = Bukkit.class.getMethod("getGlobalRegionScheduler");
                Object scheduler = getGlobalScheduler.invoke(null);
                Consumer<Object> consumer = scheduledTask -> task.run();
                Method runDelayed = scheduler.getClass().getMethod("runDelayed", Plugin.class, Consumer.class, long.class);
                runDelayed.invoke(scheduler, this, consumer, Math.max(1L, delayTicks));
                return;
            } catch (Exception e) {
                getLogger().warning("Не удалось запланировать отложенную задачу Folia: " + e.getMessage());
            }
        }
        Bukkit.getScheduler().runTaskLater(this, task, Math.max(1L, delayTicks));
    }
}
