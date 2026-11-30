package dev.toka.land.purchase;

import com.google.gson.JsonObject;
import dev.toka.storage.DocumentStore;
import java.io.IOException;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * Refunds kept for old names that have no account yet. A record is written before the claim is deleted and is paid only
 * while the claim is still deleted, so a refused deletion or a restored claim pays nothing.
 */
public final class OwedRefunds {
    private record Owed(String name, String currency, long amount) {}
    private final DocumentStore store;
    private final Map<UUID, Owed> owed = new LinkedHashMap<>();
    private final Set<UUID> paying = new HashSet<>();

    public OwedRefunds(DocumentStore store) throws IOException {
        this.store = store;
        for (String key : store.keys()) if (key.startsWith("owed.")) try {
            JsonObject data = store.load(key).orElseThrow();
            owed.put(UUID.fromString(key.substring(5)), new Owed(data.get("name").getAsString(),
                    data.get("currency").getAsString(), data.get("amount").getAsBigDecimal().longValueExact()));
        } catch (RuntimeException invalid) { throw new IOException("Invalid owed refund: " + key, invalid); }
    }

    public synchronized void add(UUID claim, String name, String currency, long amount) throws IOException {
        if (name == null || name.isBlank() || amount <= 0) throw new IllegalArgumentException("INVALID_OWED_REFUND");
        var data = new JsonObject();
        data.addProperty("name", name);
        data.addProperty("currency", currency);
        data.addProperty("amount", amount);
        store.save("owed." + claim, data);
        owed.put(claim, new Owed(name, currency, amount));
    }

    /**
     * @param accounts old names that now mean an account, keyed as {@code key} keys them
     * @param deleted whether the claim is deleted for good
     * @param paid told the claim and the amount after each payment
     */
    public synchronized void pay(Map<String, UUID> accounts, java.util.function.UnaryOperator<String> key, Predicate<UUID> deleted,
                                 PurchaseCoordinator.Ledger money, BiConsumer<UUID, Long> paid) {
        if (money == null) return;
        for (var entry : List.copyOf(owed.entrySet())) {
            UUID claim = entry.getKey();
            Owed due = entry.getValue();
            UUID account = accounts.get(key.apply(due.name()));
            if (account == null || !deleted.test(claim) || !paying.add(claim)) continue;
            money.credit(account, null, due.currency(), due.amount(), "sale:" + claim).whenComplete((status, failure) -> {
                synchronized (this) {
                    paying.remove(claim);
                    if (failure != null || !"OK".equals(status)) return;
                    // The operation id keeps a second attempt from paying twice if removing the record fails.
                    try { store.delete("owed." + claim); } catch (IOException kept) { return; }
                    owed.remove(claim);
                }
                paid.accept(claim, due.amount());
            });
        }
    }
}
