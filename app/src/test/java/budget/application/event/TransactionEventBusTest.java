package budget.application.event;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class TransactionEventBusTest {
  private static final TransactionEvent EVENT =
      new TransactionEvent("test", TransactionEvent.Type.CREATE, List.of(), List.of());

  private final TransactionEventBus eventBus = new TransactionEventBus();

  @AfterEach
  void cleanup() {
    eventBus.shutdown();
  }

  @Test
  void testPublishWithoutSubscribers() {
    Assertions.assertDoesNotThrow(() -> eventBus.publish(EVENT));
  }

  @Test
  void testPublishDeliversOnceToEachSubscriber() {
    TransactionEventSubscriber first = mock(TransactionEventSubscriber.class);
    TransactionEventSubscriber second = mock(TransactionEventSubscriber.class);
    eventBus.subscribe(first);
    eventBus.subscribe(second);

    eventBus.publish(EVENT);

    verify(first, timeout(5000)).onEvent(EVENT);
    verify(second, timeout(5000)).onEvent(EVENT);
    verifyNoMoreInteractions(first, second);
  }

  @Test
  void testFailingSubscriberDoesNotAffectOthers() {
    TransactionEventSubscriber failing = mock(TransactionEventSubscriber.class);
    TransactionEventSubscriber working = mock(TransactionEventSubscriber.class);
    doThrow(new IllegalStateException("test")).when(failing).onEvent(EVENT);
    eventBus.subscribe(failing);
    eventBus.subscribe(working);

    Assertions.assertDoesNotThrow(() -> eventBus.publish(EVENT));

    verify(failing, timeout(5000)).onEvent(EVENT);
    verify(working, timeout(5000)).onEvent(EVENT);
  }

  @Test
  void testPublishDoesNotWaitForSubscribers() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch finished = new CountDownLatch(1);
    AtomicBoolean released = new AtomicBoolean();
    eventBus.subscribe(_ -> {
      try {
        released.set(release.await(5, TimeUnit.SECONDS));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      finished.countDown();
    });

    eventBus.publish(EVENT); // would block if the subscriber ran on this thread
    release.countDown();

    Assertions.assertTrue(finished.await(5, TimeUnit.SECONDS));
    Assertions.assertTrue(released.get());
  }

  @Test
  void testPublishAfterShutdownIsRejected() {
    eventBus.subscribe(mock(TransactionEventSubscriber.class));
    eventBus.shutdown();
    Assertions.assertThrows(RejectedExecutionException.class, () -> eventBus.publish(EVENT));
  }
}
