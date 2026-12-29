package mt.vault.bukkit;

import mt.vault.api.EconomyProvider;
import mt.vault.core.Provider;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.UUID;

public class PlayerJoin implements Listener {

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();

        VaultMTBukkit plugin = VaultMTBukkit.getInstance();
        Provider providerManager = plugin.getProviderManager();
        if (providerManager == null) return;

        PlatformUtil.runAsync(plugin, () -> {
            EconomyProvider economy = providerManager.get();
            if (economy == null) return;

            if (economy.createAccount(uuid)) {
                plugin.logInfo("Создан новый счет для игрока: " + playerName);
            }
            economy.updateLastActive(uuid);
        });
    }
}
