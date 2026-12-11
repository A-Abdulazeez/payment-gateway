package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.BankAuthorizationResponse;
import az.dev.paymentgateway.payment.bank.BankCaptureResponse;
import az.dev.paymentgateway.payment.bank.BankVoidResponse;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.CapturePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.VoidPaymentResponse;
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

import java.time.Instant;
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
    private BankCaptureResponse captureBankResponse;
    private IdempotencyRecord captureIdempotencyRecord;
    private UUID captureProcessingToken;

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

        captureProcessingToken = UUID.randomUUID();

        captureIdempotencyRecord = new IdempotencyRecord(
                "capture-key-001",
                OperationType.CAPTURE,
                "capture-hash"
        );
        captureIdempotencyRecord.assignProcessingToken(captureProcessingToken);

        captureBankResponse = new BankCaptureResponse();
        captureBankResponse.setCaptureId("capture-001");
        captureBankResponse.setAuthorizationId("auth-001");
        captureBankResponse.setStatus("captured");
        captureBankResponse.setAmount(1000L);
        captureBankResponse.setCurrency("USD");
    }

    private void mockLockedRecord() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock("auth-key-001")).thenReturn(Optional.of(idempotencyRecord));
    }

    private IdempotencyRecord createCaptureRecord() {
        IdempotencyRecord record = new IdempotencyRecord(
                "capture-key-001",
                OperationType.CAPTURE,
                "capture-request-hash"
        );
        record.assignProcessingToken(processingToken);
        return record;
    }

    private BankCaptureResponse createBankCaptureResponse() {
        BankCaptureResponse response = new BankCaptureResponse();
        response.setCaptureId("capture-001");
        response.setAuthorizationId("auth-001");
        response.setStatus("captured");
        response.setAmount(1000L);
        response.setCurrency("USD");
        response.setCapturedAt(Instant.now());
        return response;
    }

    private IdempotencyRecord createVoidRecord() {
        IdempotencyRecord record = new IdempotencyRecord(
                "void-key-001",
                OperationType.VOID,
                "void-request-hash"
        );
        record.assignProcessingToken(processingToken);
        return record;
    }

    private BankVoidResponse createBankVoidResponse() {
        BankVoidResponse response = new BankVoidResponse();
        response.setVoidId("void-001");
        response.setAuthorizationId("auth-001");
        response.setStatus("voided");
        response.setVoidedAt(Instant.now());
        return response;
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

    @Test
    public void shouldSaveCapturedPaymentSuccessfully() throws Exception {
        Long paymentId = 1L;
        IdempotencyRecord captureRecord = createCaptureRecord();
        BankCaptureResponse captureResponse = createBankCaptureResponse();

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-001"))
                .thenReturn(Optional.of(captureRecord));

        when(objectMapper.writeValueAsString(any(CapturePaymentResponse.class)))
                .thenReturn("{}");

        CapturePaymentResponse result = paymentPersistenceService.saveCapturedPayment(
                paymentId, captureResponse, captureRecord, processingToken
        );

        assertNotNull(result);
        assertEquals(PaymentStatus.CAPTURED, payment.getPaymentStatus());
        assertEquals("capture-001", payment.getCaptureId());
        assertEquals(IdempotencyStatus.COMPLETED, captureRecord.getStatus());

        verify(paymentHistoryRepository).save(any(PaymentHistory.class));
        verify(idempotencyRecordRepository).save(captureRecord);
    }

    @Test
    public void shouldRejectInvalidProcessingTokenWhenSavingCapturedPayment() {
        Long paymentId = 1L;
        IdempotencyRecord captureRecord = createCaptureRecord();
        UUID wrongToken = UUID.randomUUID();

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-001"))
                .thenReturn(Optional.of(captureRecord));

        assertThrows(ResponseStatusException.class, () ->
                paymentPersistenceService.saveCapturedPayment(
                        paymentId,
                        createBankCaptureResponse(),
                        captureRecord,
                        wrongToken
                )
        );

        assertEquals(PaymentStatus.AUTHORIZED, payment.getPaymentStatus());
        verify(paymentHistoryRepository, never()).save(any());
    }

    @Test
    public void shouldThrowWhenPaymentDoesNotExistWhenSavingCapturedPayment() {
        Long paymentId = 1L;

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.empty());

        assertThrows(NoSuchElementException.class, () ->
                paymentPersistenceService.saveCapturedPayment(
                        paymentId,
                        createBankCaptureResponse(),
                        createCaptureRecord(),
                        processingToken
                )
        );
    }

    @Test
    public void shouldThrowWhenIdempotencyRecordDoesNotExistWhenSavingCapturedPayment() {
        Long paymentId = 1L;
        IdempotencyRecord captureRecord = createCaptureRecord();

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-001"))
                .thenReturn(Optional.empty());

        assertThrows(NoSuchElementException.class, () ->
                paymentPersistenceService.saveCapturedPayment(
                        paymentId,
                        createBankCaptureResponse(),
                        captureRecord,
                        processingToken
                )
        );

        assertEquals(PaymentStatus.AUTHORIZED, payment.getPaymentStatus());
        verify(paymentHistoryRepository, never()).save(any());
    }

    @Test
    public void shouldPropagateSerializationExceptionWhenSavingCapturedPayment() throws Exception {
        Long paymentId = 1L;
        IdempotencyRecord captureRecord = createCaptureRecord();

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-001"))
                .thenReturn(Optional.of(captureRecord));

        when(objectMapper.writeValueAsString(any(CapturePaymentResponse.class)))
                .thenThrow(new RuntimeException("Serialization failed"));

        assertThrows(RuntimeException.class, () ->
                paymentPersistenceService.saveCapturedPayment(
                        paymentId,
                        createBankCaptureResponse(),
                        captureRecord,
                        processingToken
                )
        );
    }

    @Test
    public void shouldSaveVoidedPaymentSuccessfully() {
        Long paymentId = 1L;
        IdempotencyRecord voidRecord = createVoidRecord();

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("void-key-001"))
                .thenReturn(Optional.of(voidRecord));

        when(objectMapper.writeValueAsString(any(VoidPaymentResponse.class))).thenReturn("{}");

        VoidPaymentResponse result = paymentPersistenceService.saveVoidedPayment(
                paymentId, createBankVoidResponse(), voidRecord, processingToken);

        assertNotNull(result);
        assertEquals(PaymentStatus.VOIDED, payment.getPaymentStatus());
        assertEquals("void-001", payment.getVoidId());
        assertEquals(IdempotencyStatus.COMPLETED, voidRecord.getStatus());

    }

    @Test
    public void shouldRejectInvalidProcessingTokenWhenSavingVoidedPayment() {
        Long paymentId = 1L;
        IdempotencyRecord voidRecord = createVoidRecord();

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("void-key-001"))
                .thenReturn(Optional.of(voidRecord));

        assertThrows(ResponseStatusException.class, () ->
                paymentPersistenceService.saveVoidedPayment(
                        paymentId,
                        createBankVoidResponse(),
                        voidRecord,
                        UUID.randomUUID()));

        assertEquals(PaymentStatus.AUTHORIZED, payment.getPaymentStatus());
    }

    @Test
    public void shouldThrowWhenPaymentDoesNotExistWhenSavingVoidedPayment() {
        Long paymentId = 1L;

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.empty());

        assertThrows(NoSuchElementException.class, () ->
                paymentPersistenceService.saveVoidedPayment(
                        paymentId,
                        createBankVoidResponse(),
                        createVoidRecord(),
                        processingToken));
    }

    @Test
    public void shouldThrowWhenIdempotencyRecordDoesNotExistWhenSavingVoidedPayment() {
        Long paymentId = 1L;
        IdempotencyRecord voidRecord = createVoidRecord();

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("void-key-001")).thenReturn(Optional.empty());

        assertThrows(NoSuchElementException.class, () ->
                paymentPersistenceService.saveVoidedPayment(
                        paymentId,
                        createBankVoidResponse(),
                        voidRecord,
                        processingToken));

        assertEquals(PaymentStatus.AUTHORIZED, payment.getPaymentStatus());
    }

    @Test
    public void shouldRejectVoidingPaymentThatIsNotAuthorized() {
        Long paymentId = 1L;
        IdempotencyRecord voidRecord = createVoidRecord();

        payment.markCaptured("capture-001");

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("void-key-001")).thenReturn(Optional.of(voidRecord));

        assertThrows(IllegalStateException.class, () ->
                paymentPersistenceService.saveVoidedPayment(
                        paymentId,
                        createBankVoidResponse(),
                        voidRecord,
                        processingToken));

        assertEquals(PaymentStatus.CAPTURED, payment.getPaymentStatus());

    }


}