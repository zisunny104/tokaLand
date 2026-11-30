package dev.toka.land.purchase;

import dev.toka.storage.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class OwedRefundsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private static final class Ledger implements PurchaseCoordinator.Ledger {
        long credited;
        public CompletableFuture<String> debit(UUID p, UUID b, String c, long a, String op) { throw new AssertionError(); }
        public CompletableFuture<String> refund(UUID p, UUID b, String c, long a, String op) { throw new AssertionError(); }
        public CompletableFuture<String> credit(UUID p, UUID s, String c, long a, String op) {
            credited += a;
            return CompletableFuture.completedFuture("OK");
        }
    }

    @Test public void paidOnceAndOnlyWhenTheNameIsAnAccountAndTheClaimIsDeleted() throws Exception {
        var folder = temporary.newFolder().toPath();
        UUID claim = UUID.randomUUID(), account = UUID.randomUUID();
        var ledger = new Ledger();
        try (var store = DocumentStore.open(new StoreConfig(Backend.JSON, folder, 1))) {
            new OwedRefunds(store).add(claim, "More", "money", 50);
        }
        try (var store = DocumentStore.open(new StoreConfig(Backend.JSON, folder, 1))) {
            var owed = new OwedRefunds(store);
            var accounts = Map.of("more", account);
            owed.pay(Map.of(), String::toLowerCase, id -> true, ledger, (id, amount) -> {});
            owed.pay(accounts, String::toLowerCase, id -> false, ledger, (id, amount) -> {});
            assertEquals(0, ledger.credited);
            owed.pay(accounts, String::toLowerCase, id -> true, ledger, (id, amount) -> {});
            owed.pay(accounts, String::toLowerCase, id -> true, ledger, (id, amount) -> {});
            assertEquals(50, ledger.credited);
            assertFalse(store.load("owed." + claim).isPresent());
        }
    }
}
