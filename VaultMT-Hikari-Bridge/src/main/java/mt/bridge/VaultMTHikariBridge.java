package mt.bridge;

import com.ghostchu.quickshop.api.QuickShopAPI;
import mt.vault.api.VaultMT;
import org.bukkit.plugin.java.JavaPlugin;

public class VaultMTHikariBridge extends JavaPlugin {

    @Override
    public void onEnable() {
        getLogger().info("Инициализация моста VaultMT <-> QuickShop-Hikari...");

        if (!VaultMT.hasProvider()) {
            getLogger().severe("Ядро VaultMT не найдено или не инициализировано! Отключаем мост.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        try {
            // Адаптер динамически обращается к VaultMT.getProvider(), поэтому переживает /emt reload
            HikariEconomyAdapter adapter = new HikariEconomyAdapter();

            QuickShopAPI api = QuickShopAPI.getInstance();

            api.getEconomyManager().provider(adapter);
            api.getEconomyManager().useProvider(adapter.name());

            getLogger().info("Мост успешно установлен! Магазины официально подключены к базе VaultMT.");
        } catch (Exception e) {
            getLogger().severe("Критическая ошибка при регистрации экономики в QuickShop!");
            e.printStackTrace();
            getServer().getPluginManager().disablePlugin(this);
        }
    }
}
