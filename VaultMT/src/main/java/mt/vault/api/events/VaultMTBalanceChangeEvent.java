package mt.vault.api.events;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import java.util.UUID;

/**
 * Ивент изменения баланса VaultMT.
 * Может прослушиваться другими плагинами (например, ChatMT) для создания
 * красивых уведомлений или обновления скорбордов.
 */
public class VaultMTBalanceChangeEvent extends Event {

    private static final HandlerList handlers = new HandlerList();

    private final UUID playerUUID;
    private final String currency;
    private final double oldBalance;
    private final double newBalance;
    private final String reason;

    // Конструктор (мы передаем isAsync, потому что БД работает в фоне)
    public VaultMTBalanceChangeEvent(UUID playerUUID, String currency, double oldBalance, double newBalance, String reason, boolean isAsync) {
        super(isAsync);
        this.playerUUID = playerUUID;
        this.currency = currency;
        this.oldBalance = oldBalance;
        this.newBalance = newBalance;
        this.reason = reason;
    }

    public UUID getPlayerUUID() {
        return playerUUID;
    }

    public String getCurrency() {
        return currency;
    }

    public double getOldBalance() {
        return oldBalance;
    }

    public double getNewBalance() {
        return newBalance;
    }

    public String getReason() {
        return reason;
    }

    // Обязательные методы для любого Bukkit Event'а
    @Override
    public HandlerList getHandlers() {
        return handlers;
    }

    public static HandlerList getHandlerList() {
        return handlers;
    }
}