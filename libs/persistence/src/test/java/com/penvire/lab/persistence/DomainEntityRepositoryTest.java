package com.penvire.lab.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PessimisticLockException;
import jakarta.transaction.TransactionalException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.hibernate.exception.LockTimeoutException;
import org.junit.jupiter.api.Test;

@QuarkusTest
class DomainEntityRepositoryTest {

  @Inject TestItemRepository repository;
  @Inject IdGenerator ids;
  @Inject EntityManager entityManager;

  @Test
  void insertsAndFindsAcrossTransactions() {
    UUID id = ids.next();
    TestItem created =
        QuarkusTransaction.requiringNew().call(() -> repository.insert(new TestItem(id, "alpha")));

    assertEquals(new TestItem(id, "alpha"), created);

    Optional<TestItem> loaded =
        QuarkusTransaction.requiringNew().call(() -> repository.findById(id));
    assertEquals(Optional.of(new TestItem(id, "alpha")), loaded);
  }

  @Test
  void returnsEmptyWhenIdNotFound() {
    UUID missing = ids.next();

    Optional<TestItem> loaded =
        QuarkusTransaction.requiringNew().call(() -> repository.findById(missing));

    assertTrue(loaded.isEmpty());
  }

  @Test
  void updatesExistingEntityInPlace() {
    UUID id = ids.next();
    QuarkusTransaction.requiringNew().run(() -> repository.insert(new TestItem(id, "before")));

    TestItem updated =
        QuarkusTransaction.requiringNew().call(() -> repository.update(new TestItem(id, "after")));

    assertEquals(new TestItem(id, "after"), updated);

    Optional<TestItem> reloaded =
        QuarkusTransaction.requiringNew().call(() -> repository.findById(id));
    assertEquals(Optional.of(new TestItem(id, "after")), reloaded);
  }

  @Test
  void rejectsUpdateWhenEntityDoesNotExist() {
    UUID missing = ids.next();

    assertThrows(
        IllegalStateException.class,
        () ->
            QuarkusTransaction.requiringNew()
                .run(() -> repository.update(new TestItem(missing, "ghost"))));
  }

  @Test
  void findByIdForUpdateLocksRowUntilCommit() throws Exception {
    UUID id = ids.next();
    QuarkusTransaction.requiringNew().run(() -> repository.insert(new TestItem(id, "locked")));

    CountDownLatch lockAcquired = new CountDownLatch(1);
    CountDownLatch releaseLock = new CountDownLatch(1);

    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      Future<?> holder =
          executor.submit(() ->
              QuarkusTransaction.requiringNew()
                  .run(() -> {
                    Optional<TestItem> found = repository.findByIdForUpdate(id);
                    assertEquals(Optional.of(new TestItem(id, "locked")), found);
                    lockAcquired.countDown();
                    try {
                      assertTrue(releaseLock.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                      Thread.currentThread().interrupt();
                      throw new IllegalStateException(e);
                    }
                  }));

      assertTrue(lockAcquired.await(10, TimeUnit.SECONDS));

      try {
        Throwable lockFailure =
            assertThrows(
                Throwable.class,
                () ->
                    QuarkusTransaction.requiringNew()
                        .run(() -> {
                          entityManager
                              .createNativeQuery("SET LOCAL lock_timeout = '100ms'")
                              .executeUpdate();
                          repository.findByIdForUpdate(id);
                        }));

        assertTrue(
            hasCause(lockFailure, PessimisticLockException.class)
                || hasCause(lockFailure, LockTimeoutException.class),
            () -> "Expected pessimistic lock failure, got: " + lockFailure);
      } finally {
        releaseLock.countDown();
      }

      holder.get(10, TimeUnit.SECONDS);
    }
  }

  @Test
  void requiresActiveTransactionForEveryOperation() {
    UUID id = ids.next();
    TestItem item = new TestItem(id, "no-tx");

    assertThrows(TransactionalException.class, () -> repository.findById(id));
    assertThrows(TransactionalException.class, () -> repository.findByIdForUpdate(id));
    assertThrows(TransactionalException.class, () -> repository.insert(item));
    assertThrows(TransactionalException.class, () -> repository.update(item));
  }

  private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
    for (Throwable current = error; current != null; current = current.getCause()) {
      if (type.isInstance(current)) {
        return true;
      }
    }
    return false;
  }
}
