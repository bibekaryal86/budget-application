package budget.application.service;

import budget.application.IntegrationBaseTest;
import budget.application.cache.CategoryCache;
import budget.application.cache.CategoryTypeCache;
import budget.application.db.dao.AccountDao;
import budget.application.db.dao.CategoryDao;
import budget.application.db.dao.CategoryTypeDao;
import budget.application.db.dao.DaoFactory;
import budget.application.db.dao.TransactionDao;
import budget.application.db.dao.TransactionItemDao;
import budget.application.event.TransactionEventBus;
import budget.application.service.domain.TransactionItemService;
import budget.application.service.domain.TransactionService;
import io.github.bibekaryal86.shdsvc.Email;
import io.github.bibekaryal86.shdsvc.dtos.EmailRequest;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

public class TransactionServiceTest extends IntegrationBaseTest {

  private Email email;
  private TransactionEventBus transactionEventBus;
  private TransactionService service;

  @BeforeEach
  void setup() {
    CategoryCache categoryCache = new CategoryCache();
    CategoryTypeCache categoryTypeCache = new CategoryTypeCache();
    DaoFactory<CategoryDao> categoryDaoFactory =
        connection -> new CategoryDao(connection, categoryCache);
    DaoFactory<CategoryTypeDao> categoryTypeDaoFactory =
        connection -> new CategoryTypeDao(connection, categoryTypeCache);
    email = Mockito.mock(Email.class);
    transactionEventBus = new TransactionEventBus();
    service =
        new TransactionService(
            testDataSource,
            email,
            TransactionDao::new,
            new TransactionItemService(
                testDataSource, TransactionItemDao::new, categoryDaoFactory, AccountDao::new),
            categoryDaoFactory,
            categoryTypeDaoFactory,
            transactionEventBus);
  }

  @AfterEach
  void cleanup() throws Exception {
    transactionEventBus.shutdown();
    testDataHelper.deleteBulkTransactions(List.of(TEST_ID));
  }

  @Test
  void testReconcileAll_NoMismatches_NoEmailSent() throws Exception {
    testDataHelper.insertBulkTransactions(1500, 100.00, 100.00, false, 0.0, 1, 3);

    service.reconcileAll();
    Mockito.verify(email, Mockito.never()).sendEmail(ArgumentMatchers.any());
  }

  @Test
  void testReconcileAll_OneMismatch_EmailSent() throws Exception {
    UUID txnId = testDataHelper.insertTransaction(UUID.randomUUID(), LocalDateTime.now(), 200.00);
    testDataHelper.insertTransactionItem(
        UUID.randomUUID(), txnId, TEST_ID, 50.00, Collections.emptyList());

    service.reconcileAll();
    ArgumentCaptor<EmailRequest> captor = ArgumentCaptor.forClass(EmailRequest.class);
    Mockito.verify(email, Mockito.times(1)).sendEmail(captor.capture());

    EmailRequest emailRequest = captor.getValue();
    Assertions.assertTrue(emailRequest.emailContent().html().contains(txnId.toString()));
  }

  @Test
  void testReconcileAll_MultipleMismatches_EmailContainsAll() throws Exception {
    UUID txnId1 = testDataHelper.insertTransaction(UUID.randomUUID(), LocalDateTime.now(), 100.00);
    testDataHelper.insertTransactionItem(
        UUID.randomUUID(), txnId1, TEST_ID, 25, Collections.emptyList());
    testDataHelper.insertTransactionItem(
        UUID.randomUUID(), txnId1, TEST_ID, 50.00, Collections.emptyList());
    testDataHelper.insertTransactionItem(
        UUID.randomUUID(), txnId1, TEST_ID, 50, Collections.emptyList());
    UUID txnId2 = testDataHelper.insertTransaction(UUID.randomUUID(), LocalDateTime.now(), 200.00);
    testDataHelper.insertTransactionItem(
        UUID.randomUUID(), txnId2, TEST_ID, 100, Collections.emptyList());
    testDataHelper.insertTransactionItem(
        UUID.randomUUID(), txnId2, TEST_ID, 50.00, Collections.emptyList());
    testDataHelper.insertTransactionItem(
        UUID.randomUUID(), txnId2, TEST_ID, 50, Collections.emptyList());
    UUID txnId3 = testDataHelper.insertTransaction(UUID.randomUUID(), LocalDateTime.now(), 100.00);

    service.reconcileAll();
    ArgumentCaptor<EmailRequest> captor = ArgumentCaptor.forClass(EmailRequest.class);
    Mockito.verify(email, Mockito.times(1)).sendEmail(captor.capture());

    EmailRequest emailRequest = captor.getValue();
    Assertions.assertTrue(emailRequest.emailContent().html().contains(txnId1.toString()));
    Assertions.assertFalse(emailRequest.emailContent().html().contains(txnId2.toString()));
    Assertions.assertTrue(emailRequest.emailContent().html().contains(txnId3.toString()));
  }

  @Test
  void testReconcileAll_PaginationHandledCorrectly() throws Exception {
    testDataHelper.insertBulkTransactions(1000, 100.00, 100.00, false, 0.0, 1, 1);
    testDataHelper.insertBulkTransactions(500, 200.00, 50.00, false, 1.0, 1, 1);

    service.reconcileAll();
    Mockito.verify(email, Mockito.times(1)).sendEmail(ArgumentMatchers.any(EmailRequest.class));
  }
}
