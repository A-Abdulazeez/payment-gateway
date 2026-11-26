package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.BankAuthorizationResponse;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.entity.Payment;
import az.dev.paymentgateway.payment.entity.PaymentHistory;
import az.dev.paymentgateway.payment.enums.IdempotencyStatus;
import az.dev.paymentgateway.payment.enums.OperationType;
import az.dev.paymentgateway.payment.enums.PaymentStatus;
import az.dev.paymentgateway.payment.repository.IdempotencyRecordRepository;
import az.dev.paymentgateway.payment.repository.PaymentHistoryRepository;
import az.dev.paymentgateway.payment.repository.PaymentRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.ObjectMapper;

import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class PaymentPersistenceServiceImplTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private PaymentHistoryRepository paymentHistoryRepository;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private PaymentPersistenceServiceImpl paymentPersistenceService;

    private AuthorizePaymentRequest request;
    private BankAuthorizationResponse bankResponse;
    private IdempotencyRecord idempotencyRecord;
    private Payment payment;
    private UUID processingToken;

    @BeforeEach
    public void setUp() {
        request = new AuthorizePaymentRequest();
        request.setCustomerId("customer-001");
        request.setOrderId("order-001");
        request.setAmount(1000L);
        request.setIdempotencyKey("auth-key-001");

        bankResponse = new BankAuthorizationResponse();
        bankResponse.setAmount(1000L);
        bankResponse.setCurrency("USD");
        bankResponse.setAuthorizationId("auth-001");
        bankResponse.setStatus("approved");

        processingToken = UUID.randomUUID();

        idempotencyRecord = new IdempotencyRecord("auth-key-001", OperationType.AUTHORIZE, "request-hash");
        idempotencyRecord.assignProcessingToken(processingToken);

        payment = Payment.createAuthorized(
                "customer-001",
                "order-001",
                1000L,
                "USD",
                "auth-001"
        );
    }

    private void mockLockedRecord() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock("auth-key-001")).thenReturn(Optional.of(idempotencyRecord));
    }

    @Test
    public void shouldSaveAuthorizedPaymentSuccessfully() {
        mockLockedRecord();

        when(paymentRepository.save(any(Payment.class)))
                .thenReturn(payment);

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenReturn("{\"authorizationId\":\"auth-001\"}");

        AuthorizePaymentResponse result =
                paymentPersistenceService.saveAuthorizedPayment(
                        request,
                        bankResponse,
                        idempotencyRecord,
                        processingToken);

        assertNotNull(result);
        assertEquals("order-001", result.getOrderId());
        assertEquals("auth-001", result.getAuthorizationId());
        assertEquals(PaymentStatus.AUTHORIZED, result.getPaymentStatus());

        assertSame(payment, idempotencyRecord.getPayment());
        assertEquals(IdempotencyStatus.COMPLETED, idempotencyRecord.getStatus()
        );

    }

    @Test
    public void shouldCreateAuthorizedPaymentWithCorrectDetails() {
        mockLockedRecord();

        when(paymentRepository.save(any(Payment.class)))
                .thenReturn(payment);

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenReturn("{}");

        paymentPersistenceService.saveAuthorizedPayment(request, bankResponse, idempotencyRecord, processingToken);

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        Payment savedPayment = captor.getValue();

        assertEquals("customer-001", savedPayment.getCustomerId());
        assertEquals("order-001", savedPayment.getOrderId());
        assertEquals(1000L, savedPayment.getAmount());
        assertEquals("USD", savedPayment.getCurrency());
        assertEquals("auth-001", savedPayment.getAuthorizationId());
        assertEquals(PaymentStatus.AUTHORIZED, savedPayment.getPaymentStatus());
    }

    @Test
    public void shouldCreatePaymentHistoryFromNullToAuthorized() {
        mockLockedRecord();

        when(paymentRepository.save(any(Payment.class)))
                .thenReturn(payment);

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenReturn("{}");

        paymentPersistenceService.saveAuthorizedPayment(request, bankResponse, idempotencyRecord, processingToken);

        ArgumentCaptor<PaymentHistory> captor = ArgumentCaptor.forClass(PaymentHistory.class);
        verify(paymentHistoryRepository).save(captor.capture());


        PaymentHistory history = captor.getValue();

        assertSame(payment, history.getPayment());
        assertNull(history.getPreviousStatus());
        assertEquals(PaymentStatus.AUTHORIZED, history.getNewStatus());
    }

    @Test
    public void shouldRejectInvalidProcessingTokenWhenSavingPayment() {
        mockLockedRecord();

        UUID wrongToken = UUID.randomUUID();

        assertThrows(ResponseStatusException.class, () -> paymentPersistenceService.saveAuthorizedPayment(
                        request,
                        bankResponse,
                        idempotencyRecord,
                        wrongToken));
    }

    @Test
    public void shouldThrowWhenIdempotencyRecordDoesNotExistWhenSavingPayment() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock(anyString()))
                .thenReturn(Optional.empty());

        assertThrows(NoSuchElementException.class, () -> paymentPersistenceService.saveAuthorizedPayment(
                        request,
                        bankResponse,
                        idempotencyRecord,
                        processingToken));
    }

    @Test
    public void shouldPropagatePaymentRepositoryException() {
        mockLockedRecord();

        when(paymentRepository.save(any(Payment.class)))
                .thenThrow(new RuntimeException("Payment save failed"));

        assertThrows(RuntimeException.class, () -> paymentPersistenceService.saveAuthorizedPayment(
                        request,
                        bankResponse,
                        idempotencyRecord,
                        processingToken));
    }

    @Test
    public void shouldPropagatePaymentHistoryRepositoryException() {
        mockLockedRecord();

        when(paymentRepository.save(any(Payment.class)))
                .thenReturn(payment);

        when(paymentHistoryRepository.save(any(PaymentHistory.class)))
                .thenThrow(new RuntimeException("History save failed"));

        assertThrows(RuntimeException.class, () -> paymentPersistenceService.saveAuthorizedPayment(
                        request,
                        bankResponse,
                        idempotencyRecord,
                        processingToken));
    }

    @Test
    public void shouldPropagateSerializationExceptionWhenSavingPayment() {
        mockLockedRecord();

        when(paymentRepository.save(any(Payment.class)))
                .thenReturn(payment);

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenThrow(new RuntimeException("Serialization failed"));

        assertThrows(
                RuntimeException.class,
                () -> paymentPersistenceService.saveAuthorizedPayment(
                        request,
                        bankResponse,
                        idempotencyRecord,
                        processingToken));
    }

    @Test
    public void shouldPropagateIdempotencyRecordSaveException() {
        mockLockedRecord();

        when(paymentRepository.save(any(Payment.class)))
                .thenReturn(payment);

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenReturn("{}");

        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenThrow(new RuntimeException("Idempotency save failed"));

        assertThrows(RuntimeException.class, () -> paymentPersistenceService.saveAuthorizedPayment(
                        request,
                        bankResponse,
                        idempotencyRecord,
                        processingToken));
    }


    @Test
    public void shouldRecoverAuthorizedPaymentSuccessfully() {
        idempotencyRecord.attachPayment(payment);
        mockLockedRecord();

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenReturn("{\"authorizationId\":\"auth-001\"}");

        AuthorizePaymentResponse result = paymentPersistenceService.recoverAuthorizedPayment(idempotencyRecord, processingToken);

        assertNotNull(result);
        assertEquals("order-001", result.getOrderId());
        assertEquals("auth-001", result.getAuthorizationId());
        assertEquals(PaymentStatus.AUTHORIZED, result.getPaymentStatus());

        assertEquals(IdempotencyStatus.COMPLETED, idempotencyRecord.getStatus());
    }

    @Test
    public void shouldRejectInvalidProcessingTokenWhenRecoveringPayment() {
        idempotencyRecord.attachPayment(payment);
        mockLockedRecord();

        assertThrows(ResponseStatusException.class, () -> paymentPersistenceService.recoverAuthorizedPayment(idempotencyRecord, UUID.randomUUID()));
    }

    @Test
    public void shouldRejectRecoveryWhenPaymentDoesNotExist() {
        mockLockedRecord();

        assertThrows(ResponseStatusException.class, () -> paymentPersistenceService.recoverAuthorizedPayment(idempotencyRecord, processingToken));
    }

    @Test
    public void shouldThrowWhenIdempotencyRecordDoesNotExistDuringRecovery() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock(anyString()))
                .thenReturn(Optional.empty());

        assertThrows(NoSuchElementException.class, () -> paymentPersistenceService.recoverAuthorizedPayment(idempotencyRecord, processingToken));
    }

    @Test
    public void shouldPropagateSerializationExceptionDuringRecovery() {
        idempotencyRecord.attachPayment(payment);
        mockLockedRecord();

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenThrow(new RuntimeException("Serialization failed"));

        assertThrows(RuntimeException.class, () -> paymentPersistenceService.recoverAuthorizedPayment(idempotencyRecord, processingToken));
    }

    @Test
    public void shouldPropagateIdempotencySaveExceptionDuringRecovery() {
        idempotencyRecord.attachPayment(payment);
        mockLockedRecord();

        when(objectMapper.writeValueAsString(any(AuthorizePaymentResponse.class)))
                .thenReturn("{}");

        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenThrow(new RuntimeException("Save failed"));

        assertThrows(RuntimeException.class, () -> paymentPersistenceService.recoverAuthorizedPayment(idempotencyRecord, processingToken));
    }
}