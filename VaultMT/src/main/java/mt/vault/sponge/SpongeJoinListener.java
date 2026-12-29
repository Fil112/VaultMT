package mt.vault.sponge;

import mt.vault.api.EconomyProvider;
import mt.vault.api.VaultMT;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.network.ServerSideConnectionEvent;

import java.util.UUID;

public class SpongeJoinListener {

    @Listener
    public void onPlayerJoin(ServerSideConnectionEvent.Join event) {
        ServerPlayer player = event.player();
        UUID uuid = player.uniqueId();
        String name = player.name();

        PlatformUtil.runAsync(() -> {
            EconomyProvider economy = VaultMT.getProvider();
            if (economy == null) return;

            if (economy.createAccount(uuid)) {
                VaultMTSponge.getInstance().getLogger().info("Создан новый счет для игрока: " + name);
            }
            economy.updateLastActive(uuid);
        });
    }
}
