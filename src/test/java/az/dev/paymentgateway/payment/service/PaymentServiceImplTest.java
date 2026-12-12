package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.*;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.request.CapturePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.CapturePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.RefundPaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.VoidPaymentResponse;
import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.entity.Payment;
import az.dev.paymentgateway.payment.enums.IdempotencyStatus;
import az.dev.paymentgateway.payment.enums.OperationType;
import az.dev.paymentgateway.payment.enums.PaymentStatus;
import az.dev.paymentgateway.payment.repository.IdempotencyRecordRepository;
import az.dev.paymentgateway.payment.repository.PaymentRepository;
import az.dev.paymentgateway.payment.util.RequestHash;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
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
public class PaymentServiceImplTest {

    @Mock
    private BankClient bankClient;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private PaymentPersistenceService paymentPersistenceService;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private PaymentRepository paymentRepository;

    @InjectMocks
    private PaymentServiceImpl paymentService;

    private AuthorizePaymentRequest request;
    private AuthorizePaymentResponse response;
    private BankAuthorizationResponse bankResponse;
    private IdempotencyRecord idempotencyRecord;
    private UUID processingToken;
    private CapturePaymentRequest captureRequest;
    private CapturePaymentResponse captureResponse;
    private BankCaptureResponse captureBankResponse;
    private IdempotencyRecord captureRecord;
    private Payment payment;
    private UUID captureProcessingToken;
    private VoidPaymentResponse voidResponse;
    private BankVoidResponse voidBankResponse;
    private IdempotencyRecord voidRecord;
    private UUID voidProcessingToken;
    private RefundPaymentResponse refundResponse;
    private BankRefundResponse refundBankResponse;
    private IdempotencyRecord refundRecord;
    private UUID refundProcessingToken;

    @BeforeEach
    public void setUp() {
        request = new AuthorizePaymentRequest();
        request.setCardNumber("4111111111111111");
        request.setCvv("123");
        request.setExpiryMonth(12);
        request.setExpiryYear(2030);
        request.setAmount(1000L);
        request.setOrderId("order-001");
        request.setCustomerId("customer-001");
        request.setIdempotencyKey("auth-key-001");

        response = new AuthorizePaymentResponse();
        response.setOrderId("order-001");
        response.setPaymentId(1L);
        response.setAmount(1000L);
        response.setCurrency("USD");
        response.setAuthorizationId("auth-001");
        response.setPaymentStatus(PaymentStatus.AUTHORIZED);

        bankResponse = new BankAuthorizationResponse();
        bankResponse.setAmount(1000L);
        bankResponse.setAuthorizationId("auth-001");
        bankResponse.setCurrency("USD");
        bankResponse.setStatus("approved");

        processingToken = UUID.randomUUID();

        idempotencyRecord = new IdempotencyRecord(
                request.getIdempotencyKey(),
                OperationType.AUTHORIZE,
                RequestHash.generateHash(request));
        idempotencyRecord.assignProcessingToken(processingToken);
    }

    private void mockNewRequest() {
        when(idempotencyRecordRepository.findByIdempotencyKey(request.getIdempotencyKey()))
                .thenReturn(Optional.empty());

        when(idempotencyService.createRecord(request.getIdempotencyKey(), OperationType.AUTHORIZE, RequestHash.generateHash(request)))
                .thenReturn(idempotencyRecord);
    }

    private HttpClientErrorException clientError(HttpStatus status) {
        return HttpClientErrorException.create(status, status.getReasonPhrase(), HttpHeaders.EMPTY, new byte[0], null);
    }

    private HttpServerErrorException serverError(HttpStatus status) {
        return HttpServerErrorException.create(status, status.getReasonPhrase(), HttpHeaders.EMPTY, new byte[0], null);
    }

    private Payment mockAuthorizedPayment() {
        Payment authorizedPayment = mock(Payment.class);

        when(authorizedPayment.getPaymentStatus()).thenReturn(PaymentStatus.AUTHORIZED);

        return authorizedPayment;
    }

    private void mockNewCaptureRequest(Long paymentId, String key) {
        captureRequest = new CapturePaymentRequest(1000L);
        String hash = RequestHash.generateHash(captureRequest, paymentId);

        payment = mock(Payment.class);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.AUTHORIZED);
        when(payment.getAmount()).thenReturn(1000L);
        when(payment.getAuthorizationId()).thenReturn("auth-001");

        captureProcessingToken = UUID.randomUUID();

        captureRecord = new IdempotencyRecord(
                key,
                OperationType.CAPTURE,
                hash);
        captureRecord.assignProcessingToken(captureProcessingToken);

        captureResponse = new CapturePaymentResponse();
        captureResponse.setPaymentId(paymentId);
        captureResponse.setAmount(1000L);
        captureResponse.setCurrency("USD");
        captureResponse.setAuthorizationId("auth-001");
        captureResponse.setCaptureId("capture-001");
        captureResponse.setPaymentStatus(PaymentStatus.CAPTURED);

        captureBankResponse = new BankCaptureResponse();
        captureBankResponse.setCaptureId("capture-001");
        captureBankResponse.setAuthorizationId("auth-001");
        captureBankResponse.setAmount(1000L);
        captureBankResponse.setCurrency("USD");
        captureBankResponse.setStatus("CAPTURED");

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findById(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyService.createRecord(
                key, OperationType.CAPTURE, hash))
                .thenReturn(captureRecord);
    }

    private void mockNewVoidRequest(Long paymentId, String key) {
        String hash = RequestHash.generateHash(paymentId);

        payment = mock(Payment.class);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.AUTHORIZED);
        when(payment.getAuthorizationId()).thenReturn("auth-001");

        voidProcessingToken = UUID.randomUUID();

        voidRecord = new IdempotencyRecord(
                key,
                OperationType.VOID,
                hash);
        voidRecord.assignProcessingToken(voidProcessingToken);

        voidResponse = new VoidPaymentResponse();
        voidResponse.setPaymentId(paymentId);
        voidResponse.setOrderId("order-001");
        voidResponse.setAuthorizationId("auth-001");
        voidResponse.setAmount(1000L);
        voidResponse.setCurrency("USD");
        voidResponse.setVoidId("void-001");
        voidResponse.setPaymentStatus(PaymentStatus.VOIDED);
        voidResponse.setVoidedAt(Instant.now());

        voidBankResponse = new BankVoidResponse();
        voidBankResponse.setVoidId("void-001");
        voidBankResponse.setAuthorizationId("auth-001");
        voidBankResponse.setStatus("voided");
        voidBankResponse.setVoidedAt(Instant.now());

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(paymentRepository.findById(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyService.createRecord(
                key, OperationType.VOID, hash))
                .thenReturn(voidRecord);
    }

    private void mockNewRefundRequest(Long paymentId, String key) {
        String hash = RequestHash.generateHash(paymentId);

        payment = mock(Payment.class);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);
        when(payment.getAmount()).thenReturn(1000L);
        when(payment.getCaptureId()).thenReturn("capture-001");

        refundProcessingToken = UUID.randomUUID();

        refundRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        refundRecord.assignProcessingToken(refundProcessingToken);

        refundBankResponse = new BankRefundResponse();
        refundBankResponse.setRefundId("refund-001");
        refundBankResponse.setCaptureId("capture-001");
        refundBankResponse.setStatus("refunded");
        refundBankResponse.setAmount(1000L);
        refundBankResponse.setCurrency("USD");

        refundResponse = new RefundPaymentResponse();
        refundResponse.setPaymentId(paymentId);
        refundResponse.setOrderId("order-001");
        refundResponse.setCaptureId("capture-001");
        refundResponse.setAmount(1000L);
        refundResponse.setCurrency("USD");
        refundResponse.setRefundId("refund-001");
        refundResponse.setPaymentStatus(PaymentStatus.REFUNDED);

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(payment));

        when(paymentRepository.findById(paymentId))
                .thenReturn(Optional.of(payment));

        when(idempotencyService.createRecord(key, OperationType.REFUND, hash))
                .thenReturn(refundRecord);
    }

    private IdempotencyRecord createCaptureRecord(String key, String hash) {
        IdempotencyRecord record = new IdempotencyRecord(
                key,
                OperationType.CAPTURE,
                hash);
        record.assignProcessingToken(UUID.randomUUID());
        return record;
    }

    private IdempotencyRecord createVoidRecord (String key, String hash) {
        IdempotencyRecord record = new IdempotencyRecord(
                key,
                OperationType.VOID,
                hash);
        record.assignProcessingToken(UUID.randomUUID());
        return record;
    }

    private void mockCaptureBankSuccess(String key) {
        when(bankClient.capture(any(BankCaptureRequest.class), eq(key)))
                .thenReturn(captureBankResponse);

        when(paymentPersistenceService.saveCapturedPayment(
                anyLong(), any(), any(), any()))
                .thenReturn(captureResponse);
    }

    private void mockVoidBankSuccess(String key) {
        when(bankClient.voidPayment(any(BankVoidRequest.class), eq(key)))
                .thenReturn(voidBankResponse);

        when(paymentPersistenceService.saveVoidedPayment(
                anyLong(), any(), any(), any()))
                .thenReturn(voidResponse);
    }

    private void mockRefundBankSuccess(Long paymentId, String key) {
        when(bankClient.refund(any(BankRefundRequest.class), eq(key)))
                .thenReturn(refundBankResponse);

        when(paymentPersistenceService.saveRefundedPayment(
                eq(paymentId), eq(refundBankResponse), eq(refundRecord), eq(refundProcessingToken)))
                .thenReturn(refundResponse);
    }

    @Test
    public void shouldAuthorizePaymentSuccessfully() {
        mockNewRequest();

        when(bankClient.authorize(any(BankAuthorizationRequest.class), eq("auth-key-001")))
                .thenReturn(bankResponse);

        when(paymentPersistenceService.saveAuthorizedPayment(
                eq(request),
                eq(bankResponse),
                eq(idempotencyRecord),
                eq(processingToken)
        )).thenReturn(response);

        AuthorizePaymentResponse result = paymentService.authorizePayment(request);

        assertNotNull(result);
        assertEquals("auth-001", result.getAuthorizationId());
        assertEquals(PaymentStatus.AUTHORIZED, result.getPaymentStatus());
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 402, 409})
    public void shouldMarkRecordFailedWhenBankReturnsClientError(int statusCode) {
        mockNewRequest();

        HttpClientErrorException exception = clientError(HttpStatus.valueOf(statusCode));

        when(bankClient.authorize(any(BankAuthorizationRequest.class), anyString()))
                .thenThrow(exception);

        assertThrows(HttpClientErrorException.class, () -> paymentService.authorizePayment(request));
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 503})
    public void shouldLeaveRecordProcessingWhenBankReturnsServerError(int statusCode) {
        mockNewRequest();

        HttpServerErrorException exception = serverError(HttpStatus.valueOf(statusCode));

        when(bankClient.authorize(any(BankAuthorizationRequest.class), anyString()))
                .thenThrow(exception);

        assertThrows(HttpServerErrorException.class, () -> paymentService.authorizePayment(request));
    }

    @Test
    public void shouldLeaveRecordProcessingWhenBankTimesOut() {
        mockNewRequest();

        when(bankClient.authorize(any(BankAuthorizationRequest.class), anyString()))
                .thenThrow(new ResourceAccessException("Connection timed out"));

        assertThrows(ResourceAccessException.class, () -> paymentService.authorizePayment(request));

    }

    @Test
    public void shouldPropagatePersistenceException() {
        mockNewRequest();

        when(bankClient.authorize(any(BankAuthorizationRequest.class), anyString()))
                .thenReturn(bankResponse);

        when(paymentPersistenceService.saveAuthorizedPayment(
                any(), any(), any(), any()))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(RuntimeException.class, () -> paymentService.authorizePayment(request));
    }

    @Test
    public void shouldPropagateUnexpectedRecordCreationException() {
        when(idempotencyRecordRepository.findByIdempotencyKey(request.getIdempotencyKey())).thenReturn(Optional.empty());

        when(idempotencyService.createRecord(anyString(), any(), anyString()))
                .thenThrow(new IllegalStateException("Database unavailable"));

        assertThrows(IllegalStateException.class, () -> paymentService.authorizePayment(request));
    }


    @Test
    public void shouldReplayCompletedAuthorization() {
        idempotencyRecord.complete("stored-response");

        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(objectMapper.readValue(
                eq("stored-response"),
                eq(AuthorizePaymentResponse.class)
        )).thenReturn(response);

        AuthorizePaymentResponse result = paymentService.authorizePayment(request);

        assertEquals("auth-001", result.getAuthorizationId());
    }

    @Test
    public void shouldRejectSameKeyWithDifferentPayload() {
        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        request.setAmount(2000L);

        assertThrows(IllegalArgumentException.class, () -> paymentService.authorizePayment(request));
    }

    @Test
    public void shouldRejectInvalidStoredResponseJson() {
        idempotencyRecord.complete("invalid-json");

        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(objectMapper.readValue(anyString(), eq(AuthorizePaymentResponse.class)))
                .thenThrow(new RuntimeException("Invalid JSON"));

        assertThrows(IllegalStateException.class, () -> paymentService.authorizePayment(request));
    }


    @Test
    public void shouldPropagateConflictWhenRecoveryClaimIsRejected() {
        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.claimRecovery(anyString()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> paymentService.authorizePayment(request));
    }

    @Test
    public void shouldRecoverExpiredProcessingRecordWithPayment() {
        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.claimRecovery(anyString()))
                .thenReturn(new RecoveryClaim(idempotencyRecord, true));

        when(paymentPersistenceService.recoverAuthorizedPayment(idempotencyRecord, processingToken))
                .thenReturn(response);

        AuthorizePaymentResponse result = paymentService.authorizePayment(request);

        assertEquals("auth-001", result.getAuthorizationId());
    }

    @Test
    public void shouldRetryExpiredProcessingRecordWithoutPayment() {
        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.claimRecovery(anyString()))
                .thenReturn(new RecoveryClaim(idempotencyRecord, false));

        when(bankClient.authorize(any(BankAuthorizationRequest.class), anyString()))
                .thenReturn(bankResponse);

        when(paymentPersistenceService.saveAuthorizedPayment(request, bankResponse, idempotencyRecord, processingToken))
                .thenReturn(response);

        AuthorizePaymentResponse result = paymentService.authorizePayment(request);

        assertEquals("auth-001", result.getAuthorizationId());
    }

    @Test
    public void shouldPropagatePaymentRecoveryException() {
        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.claimRecovery(anyString()))
                .thenReturn(new RecoveryClaim(idempotencyRecord, true));

        when(paymentPersistenceService.recoverAuthorizedPayment(any(), any()))
                .thenThrow(new RuntimeException("Recovery failed"));

        assertThrows(RuntimeException.class, () -> paymentService.authorizePayment(request));
    }

    @Test
    public void shouldPropagateRecoveryClaimException() {
        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.claimRecovery(anyString()))
                .thenThrow(new RuntimeException("Recovery claim failed"));

        assertThrows(RuntimeException.class, () -> paymentService.authorizePayment(request));
    }

    @Test
    public void shouldRestartFailedRecordAndRetry() {
        idempotencyRecord.fail();

        IdempotencyRecord restartedRecord = new IdempotencyRecord(
                request.getIdempotencyKey(),
                OperationType.AUTHORIZE,
                RequestHash.generateHash(request));

        UUID newToken = UUID.randomUUID();
        restartedRecord.assignProcessingToken(newToken);

        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.restartFailedRecord(anyString()))
                .thenReturn(restartedRecord);

        when(bankClient.authorize(any(BankAuthorizationRequest.class), anyString()))
                .thenReturn(bankResponse);

        when(paymentPersistenceService.saveAuthorizedPayment(
                request, bankResponse, restartedRecord, newToken
        )).thenReturn(response);

        AuthorizePaymentResponse result = paymentService.authorizePayment(request);

        assertEquals(PaymentStatus.AUTHORIZED, result.getPaymentStatus());

    }

    @Test
    public void shouldPropagateRestartFailedRecordException() {
        idempotencyRecord.fail();

        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.restartFailedRecord(anyString()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> paymentService.authorizePayment(request));
    }


    @Test
    public void shouldHandleConcurrentRequestWhenRecordAlreadyExists() {
        idempotencyRecord.complete("stored-response");

        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(idempotencyRecord));

        when(idempotencyService.createRecord(anyString(), any(), anyString()))
                .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        when(objectMapper.readValue(
                eq("stored-response"),
                eq(AuthorizePaymentResponse.class)
        )).thenReturn(response);

        AuthorizePaymentResponse result = paymentService.authorizePayment(request);

        assertEquals("auth-001", result.getAuthorizationId());
    }

    @Test
    public void shouldPropagateWhenConcurrentRecordCannotBeFound() {
        when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
                .thenReturn(Optional.empty());

        when(idempotencyService.createRecord(anyString(), any(), anyString()))
                .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        assertThrows(NoSuchElementException.class, () -> paymentService.authorizePayment(request));
    }


    @Test
    public void shouldCapturePaymentSuccessfully() {
        Long paymentId = 1L;
        String key = "capture-key-001";

        mockNewCaptureRequest(paymentId, key);
        mockCaptureBankSuccess(key);

        CapturePaymentResponse result = paymentService.capturePayment(paymentId, captureRequest, key);

        assertNotNull(result);
        assertEquals("capture-001", result.getCaptureId());
        assertEquals(PaymentStatus.CAPTURED, result.getPaymentStatus());
    }

    @Test
    public void shouldThrowNotFoundWhenPaymentDoesNotExist() {
        Long paymentId = 1L;
        String key = "capture-key-002";

        captureRequest = new CapturePaymentRequest(1000L);

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findById(paymentId))
                .thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldRejectCaptureWhenPaymentIsNotAuthorized() {
        Long paymentId = 1L;
        String key = "capture-key-003";

        captureRequest = new CapturePaymentRequest(1000L);

        Payment capturedPayment = mock(Payment.class);
        when(capturedPayment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findById(paymentId))
                .thenReturn(Optional.of(capturedPayment));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldRejectCaptureWhenAmountDoesNotMatchPaymentAmount() {
        Long paymentId = 1L;
        String key = "capture-key-004";

        captureRequest = new CapturePaymentRequest(500L);

        Payment authorizedPayment = mock(Payment.class);
        when(authorizedPayment.getPaymentStatus()).thenReturn(PaymentStatus.AUTHORIZED);
        when(authorizedPayment.getAmount()).thenReturn(1000L);

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findById(paymentId))
                .thenReturn(Optional.of(authorizedPayment));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    public void shouldCreateCaptureIdempotencyRecord() {
        Long paymentId = 1L;
        String key = "capture-key-005";

        mockNewCaptureRequest(paymentId, key);
        mockCaptureBankSuccess(key);

        paymentService.capturePayment(paymentId, captureRequest, key);

        verify(idempotencyService).createRecord(
                key,
                OperationType.CAPTURE,
                RequestHash.generateHash(captureRequest, paymentId));
    }

    @Test
    public void shouldSendCorrectCaptureRequestToBank() {
        Long paymentId = 1L;
        String key = "capture-key-006";

        mockNewCaptureRequest(paymentId, key);
        mockCaptureBankSuccess(key);

        ArgumentCaptor<BankCaptureRequest> captor = ArgumentCaptor.forClass(BankCaptureRequest.class);

        paymentService.capturePayment(paymentId, captureRequest, key);

        verify(bankClient).capture(captor.capture(), eq(key));

        assertEquals(1000L, captor.getValue().getAmount());
        assertEquals("auth-001", captor.getValue().getAuthorizationId());
    }

    @Test
    public void shouldPassCorrectIdempotencyKeyToBank() {
        Long paymentId = 1L;
        String key = "capture-key-007";

        mockNewCaptureRequest(paymentId, key);
        mockCaptureBankSuccess(key);

        paymentService.capturePayment(paymentId, captureRequest, key);

        verify(bankClient).capture(any(BankCaptureRequest.class), eq(key));
    }

    @Test
    public void shouldSaveCapturedPaymentWithCorrectProcessingToken() {
        Long paymentId = 1L;
        String key = "capture-key-008";

        mockNewCaptureRequest(paymentId, key);
        mockCaptureBankSuccess(key);

        paymentService.capturePayment(paymentId, captureRequest, key);

        verify(paymentPersistenceService).saveCapturedPayment(
                paymentId,
                captureBankResponse,
                captureRecord,
                captureProcessingToken);
    }

    @Test
    public void shouldReplayCompletedCapture() throws Exception {
        Long paymentId = 1L;
        String key = "capture-key-009";

        captureRequest = new CapturePaymentRequest(1000L);
        String hash = RequestHash.generateHash(captureRequest, paymentId);

        IdempotencyRecord record = createCaptureRecord(key, hash);
        record.complete("stored-response");

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(record));

        when(objectMapper.readValue(
                "stored-response",
                CapturePaymentResponse.class))
                .thenReturn(new CapturePaymentResponse());

        CapturePaymentResponse result = paymentService.capturePayment(paymentId, captureRequest, key);

        assertNotNull(result);
    }

    @Test
    public void shouldRejectCaptureKeyBelongingToDifferentOperation() {
        Long paymentId = 1L;
        String key = "capture-key-010";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord record = new IdempotencyRecord(
                key,
                OperationType.AUTHORIZE,
                "some-hash");

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(record));

        assertThrows(IllegalArgumentException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldRejectCaptureKeyWithDifferentRequestHash() {
        Long paymentId = 1L;
        String key = "capture-key-011";

        captureRequest = new CapturePaymentRequest(2000L);

        IdempotencyRecord record = createCaptureRecord(
                key,
                RequestHash.generateHash(new CapturePaymentRequest(1000L), paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(record));

        assertThrows(IllegalArgumentException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldRejectInvalidStoredCaptureResponse() throws Exception {
        Long paymentId = 1L;
        String key = "capture-key-012";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord record = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));
        record.complete("invalid-json");

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(record));

        when(objectMapper.readValue(anyString(), eq(CapturePaymentResponse.class)))
                .thenThrow(new RuntimeException("Invalid JSON"));

        assertThrows(IllegalStateException.class,
                () -> paymentService.capturePayment(paymentId, captureRequest, key));

        verifyNoInteractions(bankClient, paymentPersistenceService);
    }

    @Test
    public void shouldPropagateConflictWhenCaptureRecoveryIsRejected() {
        Long paymentId = 1L;
        String key = "capture-key-013";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord record = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(record));

        when(idempotencyService.claimRecovery(key))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldRecoverExpiredProcessingCapture() {
        Long paymentId = 1L;
        String key = "capture-key-014";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord originalRecord = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));

        IdempotencyRecord recoveredRecord = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(originalRecord));

        when(idempotencyService.claimRecovery(key))
                .thenReturn(new RecoveryClaim(recoveredRecord, false));

        Payment payment = mockAuthorizedPayment();
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));

        mockCaptureBankSuccess(key);

        paymentService.capturePayment(paymentId, captureRequest, key);

        verify(bankClient).capture(any(BankCaptureRequest.class), eq(key));
        verify(paymentPersistenceService).saveCapturedPayment(
                paymentId,
                captureBankResponse,
                recoveredRecord,
                recoveredRecord.getProcessingToken());
    }

    @Test
    public void shouldPropagateCaptureRecoveryException() {
        Long paymentId = 1L;
        String key = "capture-key-015";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord record = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(record));

        when(idempotencyService.claimRecovery(key))
                .thenThrow(new RuntimeException("Recovery failed"));

        assertThrows(RuntimeException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldRestartFailedCaptureAndRetry() {
        Long paymentId = 1L;
        String key = "capture-key-016";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord failedRecord = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));
        failedRecord.fail();

        IdempotencyRecord restartedRecord = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(failedRecord));

        when(idempotencyService.restartFailedRecord(key))
                .thenReturn(restartedRecord);

        Payment payment = mockAuthorizedPayment();
        when(payment.getAuthorizationId()).thenReturn("auth-001");
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));


        mockCaptureBankSuccess(key);

        paymentService.capturePayment(paymentId, captureRequest, key);

        verify(idempotencyService).restartFailedRecord(key);
        verify(bankClient).capture(any(BankCaptureRequest.class), eq(key));
    }

    @Test
    public void shouldPropagateRestartFailedCaptureException() {
        Long paymentId = 1L;
        String key = "capture-key-017";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord record = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));
        record.fail();

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.of(record));

        when(idempotencyService.restartFailedRecord(key))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));

        verifyNoInteractions(bankClient, paymentPersistenceService);
    }

    @Test
    public void shouldHandleConcurrentCaptureRequestWhenRecordAlreadyExists() throws Exception {
        Long paymentId = 1L;
        String key = "capture-key-018";

        captureRequest = new CapturePaymentRequest(1000L);

        IdempotencyRecord record = createCaptureRecord(
                key, RequestHash.generateHash(captureRequest, paymentId));
        record.complete("stored-response");

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(record));

        Payment payment = mockAuthorizedPayment();
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
        when(payment.getAmount()).thenReturn(1000L);

        when(idempotencyService.createRecord(anyString(), any(), anyString()))
                .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        when(objectMapper.readValue(anyString(), eq(CapturePaymentResponse.class)))
                .thenReturn(new CapturePaymentResponse());

        CapturePaymentResponse result = paymentService.capturePayment(paymentId, captureRequest, key);

        assertNotNull(result);
    }

    @Test
    public void shouldPropagateWhenConcurrentCaptureRecordCannotBeFound() {
        Long paymentId = 1L;
        String key = "capture-key-019";

        captureRequest = new CapturePaymentRequest(1000L);

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        Payment payment = mockAuthorizedPayment();
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
        when(payment.getAmount()).thenReturn(1000L);

        when(idempotencyService.createRecord(anyString(), any(), anyString()))
                .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        assertThrows(NoSuchElementException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 402, 409})
    public void shouldMarkCaptureRecordFailedWhenBankReturnsClientError(int statusCode) {
        Long paymentId = 1L;
        String key = "capture-key-020";

        mockNewCaptureRequest(paymentId, key);

        HttpClientErrorException exception =
                clientError(HttpStatus.valueOf(statusCode));

        when(bankClient.capture(any(BankCaptureRequest.class), eq(key)))
                .thenThrow(exception);

        assertThrows(HttpClientErrorException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }



    @ParameterizedTest
    @ValueSource(ints = {500, 503})
    public void shouldLeaveCaptureRecordProcessingWhenBankReturnsServerError(int statusCode) {
        Long paymentId = 1L;
        String key = "capture-key-022";

        mockNewCaptureRequest(paymentId, key);

        when(bankClient.capture(any(BankCaptureRequest.class), eq(key)))
                .thenThrow(serverError(HttpStatus.valueOf(statusCode)));

        assertThrows(HttpServerErrorException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldLeaveCaptureRecordProcessingWhenBankTimesOut() {
        Long paymentId = 1L;
        String key = "capture-key-023";

        mockNewCaptureRequest(paymentId, key);

        when(bankClient.capture(any(BankCaptureRequest.class), eq(key)))
                .thenThrow(new ResourceAccessException("Connection timed out"));

        assertThrows(ResourceAccessException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldPropagateCapturePersistenceException() {
        Long paymentId = 1L;
        String key = "capture-key-024";

        mockNewCaptureRequest(paymentId, key);

        when(bankClient.capture(any(BankCaptureRequest.class), eq(key)))
                .thenReturn(captureBankResponse);

        when(paymentPersistenceService.saveCapturedPayment(anyLong(), any(), any(), any()))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(RuntimeException.class, () -> paymentService.capturePayment(paymentId, captureRequest, key));
    }

    @Test
    public void shouldVoidPaymentSuccessfully() {
        Long paymentId = 1L;
        String key = "void-key-001";

        mockNewVoidRequest(paymentId, key);
        mockVoidBankSuccess(key);

        VoidPaymentResponse result = paymentService.voidPayment(paymentId, key);

        assertNotNull(result);
        assertEquals("void-001", result.getVoidId());
        assertEquals(PaymentStatus.VOIDED, result.getPaymentStatus());
    }

    @Test
    public void shouldThrowNotFoundWhenVoidPaymentDoesNotExist() {
        Long paymentId = 1L;
        String key = "void-key-002";

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> paymentService.voidPayment(paymentId, key));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    public void shouldRejectVoidWhenPaymentIsNotAuthorized() {
        Long paymentId = 1L;
        String key = "void-key-003";

        Payment capturedPayment = mock(Payment.class);
        when(capturedPayment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.of(capturedPayment));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> paymentService.voidPayment(paymentId, key));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldCreateVoidIdempotencyRecord() {
        Long paymentId = 1L;
        String key = "void-key-004";

        mockNewVoidRequest(paymentId, key);
        mockVoidBankSuccess(key);

        paymentService.voidPayment(paymentId, key);

        verify(idempotencyService).createRecord(
                key,
                OperationType.VOID,
                RequestHash.generateHash(paymentId));
    }

    @Test
    public void shouldSendCorrectVoidRequestToBank() {
        Long paymentId = 1L;
        String key = "void-key-005";

        mockNewVoidRequest(paymentId, key);
        mockVoidBankSuccess(key);

        ArgumentCaptor<BankVoidRequest> captor = ArgumentCaptor.forClass(BankVoidRequest.class);

        paymentService.voidPayment(paymentId, key);

        verify(bankClient).voidPayment(captor.capture(), eq(key));

        assertEquals("auth-001", captor.getValue().authorizationId());
    }

    @Test
    public void shouldSaveVoidedPaymentWithCorrectProcessingToken() {
        Long paymentId = 1L;
        String key = "void-key-006";

        mockNewVoidRequest(paymentId, key);
        mockVoidBankSuccess(key);

        paymentService.voidPayment(paymentId, key);

        verify(paymentPersistenceService).saveVoidedPayment(
                paymentId,
                voidBankResponse,
                voidRecord,
                voidProcessingToken);
    }

    @Test
    public void shouldReturnStoredResponseForCompletedVoid() throws Exception {
        Long paymentId = 1L;
        String key = "void-key-007";
        String requestHash = RequestHash.generateHash(paymentId);

        IdempotencyRecord completedRecord = mock(IdempotencyRecord.class);

        when(completedRecord.getOperationType()).thenReturn(OperationType.VOID);
        when(completedRecord.getRequestHash()).thenReturn(requestHash);
        when(completedRecord.getStatus()).thenReturn(IdempotencyStatus.COMPLETED);
        when(completedRecord.getResponse()).thenReturn("stored-response");

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(completedRecord));

        VoidPaymentResponse storedResponse = new VoidPaymentResponse();
        when(objectMapper.readValue("stored-response", VoidPaymentResponse.class))
                .thenReturn(storedResponse);

        VoidPaymentResponse result = paymentService.voidPayment(paymentId, key);

        assertSame(storedResponse, result);
    }

    @Test
    public void shouldRejectVoidWhenIdempotencyKeyBelongsToAnotherOperation() {
        Long paymentId = 1L;
        String key = "void-key-008";

        IdempotencyRecord existingRecord = mock(IdempotencyRecord.class);
        when(existingRecord.getOperationType()).thenReturn(OperationType.CAPTURE);

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(existingRecord));

        assertThrows(IllegalArgumentException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldRejectVoidWhenRequestHashDoesNotMatch() {
        Long paymentId = 1L;
        String key = "void-key-009";

        IdempotencyRecord existingRecord = mock(IdempotencyRecord.class);

        when(existingRecord.getOperationType()).thenReturn(OperationType.VOID);
        when(existingRecord.getRequestHash()).thenReturn("different-hash");

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(existingRecord));

        assertThrows(IllegalArgumentException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldPropagateConflictWhenVoidRecoveryClaimIsRejected() {
        Long paymentId = 1L;
        String key = "void-key-011";

        IdempotencyRecord record = createVoidRecord(key, RequestHash.generateHash(paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));

        when(idempotencyService.claimRecovery(key)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldRecoverExpiredProcessingVoid() {
        Long paymentId = 1L;
        String key = "void-key-012";

        IdempotencyRecord originalRecord = createVoidRecord(key, RequestHash.generateHash(paymentId));

        IdempotencyRecord recoveredRecord = createVoidRecord(key, RequestHash.generateHash(paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(originalRecord));

        when(idempotencyService.claimRecovery(key)).thenReturn(new RecoveryClaim(recoveredRecord, false));

        Payment payment = mockAuthorizedPayment();
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));

        mockVoidBankSuccess(key);

        paymentService.voidPayment(paymentId, key);

        verify(bankClient).voidPayment(any(BankVoidRequest.class), eq(key));

        verify(paymentPersistenceService).saveVoidedPayment(
                paymentId,
                voidBankResponse,
                recoveredRecord,
                recoveredRecord.getProcessingToken());
    }

    @Test
    public void shouldPropagateVoidRecoveryException() {
        Long paymentId = 1L;
        String key = "void-key-013";

        IdempotencyRecord record = createVoidRecord(key, RequestHash.generateHash(paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));

        when(idempotencyService.claimRecovery(key)).thenThrow(new RuntimeException("Recovery failed"));

        assertThrows(RuntimeException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldRestartFailedVoidAndRetry() {
        Long paymentId = 1L;
        String key = "void-key-014";

        IdempotencyRecord failedRecord = createVoidRecord(key, RequestHash.generateHash(paymentId));
        failedRecord.fail();

        IdempotencyRecord restartedRecord = createVoidRecord(key, RequestHash.generateHash(paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(failedRecord));

        when(idempotencyService.restartFailedRecord(key)).thenReturn(restartedRecord);

        Payment payment = mockAuthorizedPayment();
        when(payment.getAuthorizationId()).thenReturn("auth-001");
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));

        mockVoidBankSuccess(key);

        paymentService.voidPayment(paymentId, key);

        verify(idempotencyService).restartFailedRecord(key);
        verify(bankClient).voidPayment(any(BankVoidRequest.class), eq(key));
        verify(paymentPersistenceService).saveVoidedPayment(
                paymentId,
                voidBankResponse,
                restartedRecord,
                restartedRecord.getProcessingToken());
    }

    @Test
    public void shouldPropagateRestartFailedVoidException() {
        Long paymentId = 1L;
        String key = "void-key-015";

        IdempotencyRecord failedRecord = createVoidRecord(key, RequestHash.generateHash(paymentId));
        failedRecord.fail();

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(failedRecord));

        when(idempotencyService.restartFailedRecord(key)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldHandleConcurrentVoidRequestWhenRecordAlreadyExists() throws Exception {
        Long paymentId = 1L;
        String key = "void-key-016";

        IdempotencyRecord record = createVoidRecord(
                key, RequestHash.generateHash(paymentId));
        record.complete("stored-response");

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(record));

        when(idempotencyService.createRecord(
                key, OperationType.VOID, RequestHash.generateHash(paymentId)))
                .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        Payment payment = mock(Payment.class);

        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.AUTHORIZED);

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.of(payment));

        VoidPaymentResponse storedResponse = new VoidPaymentResponse();

        when(objectMapper.readValue("stored-response", VoidPaymentResponse.class)).thenReturn(storedResponse);

        VoidPaymentResponse result = paymentService.voidPayment(paymentId, key);

        assertSame(storedResponse, result);
    }

    @Test
    public void shouldPropagateWhenConcurrentVoidRecordCannotBeFound() {
        Long paymentId = 1L;
        String key = "void-key-017";

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());

        Payment payment = mockAuthorizedPayment();

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.of(payment));
        when(idempotencyService.createRecord(
                key, OperationType.VOID, RequestHash.generateHash(paymentId)))
                .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        assertThrows(NoSuchElementException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldMarkVoidAsFailedWhenBankReturnsClientError() {
        Long paymentId = 1L;
        String key = "void-key-018";

        mockNewVoidRequest(paymentId, key);

        when(bankClient.voidPayment(any(BankVoidRequest.class), eq(key))).thenThrow(new HttpClientErrorException(HttpStatus.CONFLICT));

        assertThrows(HttpClientErrorException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldNotMarkVoidAsFailedWhenBankReturnsServerError() {
        Long paymentId = 1L;
        String key = "void-key-019";

        mockNewVoidRequest(paymentId, key);

        when(bankClient.voidPayment(any(BankVoidRequest.class), eq(key))).thenThrow(new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(HttpServerErrorException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldNotMarkVoidAsFailedWhenBankRequestTimesOut() {
        Long paymentId = 1L;
        String key = "void-key-020";

        mockNewVoidRequest(paymentId, key);

        when(bankClient.voidPayment(any(BankVoidRequest.class), eq(key))).thenThrow(new ResourceAccessException("Connection timed out"));

        assertThrows(ResourceAccessException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldPropagatePersistenceExceptionAfterSuccessfulVoid() {
        Long paymentId = 1L;
        String key = "void-key-021";

        mockNewVoidRequest(paymentId, key);
        mockVoidBankSuccess(key);

        when(paymentPersistenceService.saveVoidedPayment(
                paymentId,
                voidBankResponse,
                voidRecord,
                voidProcessingToken))
                .thenThrow(new RuntimeException("Database failure"));

        assertThrows(RuntimeException.class, () -> paymentService.voidPayment(paymentId, key));
    }

    @Test
    public void shouldRefundPaymentSuccessfully() {
        Long paymentId = 1L;
        String key = "refund-key-001";

        mockNewRefundRequest(paymentId, key);
        mockRefundBankSuccess(paymentId, key);

        RefundPaymentResponse result = paymentService.refundPayment(paymentId, key);

        assertNotNull(result);
        assertEquals("refund-001", result.getRefundId());
        assertEquals(PaymentStatus.REFUNDED, result.getPaymentStatus());
    }

    @Test
    public void shouldThrowNotFoundWhenRefundPaymentDoesNotExist() {
        Long paymentId = 1L;
        String key = "refund-key-002";

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldRejectRefundWhenPaymentIsNotCaptured() {
        Long paymentId = 1L;
        String key = "refund-key-003";

        Payment authorizedPayment = mock(Payment.class);
        when(authorizedPayment.getPaymentStatus()).thenReturn(PaymentStatus.AUTHORIZED);

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty());

        when(paymentRepository.findByIdWithLock(paymentId))
                .thenReturn(Optional.of(authorizedPayment));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> paymentService.refundPayment(paymentId, key));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldCreateRefundIdempotencyRecord() {
        Long paymentId = 1L;
        String key = "refund-key-004";

        mockNewRefundRequest(paymentId, key);
        mockRefundBankSuccess(paymentId, key);

        paymentService.refundPayment(paymentId, key);

        verify(idempotencyService).createRecord(
                key,
                OperationType.REFUND,
                RequestHash.generateHash(paymentId));
    }

    @Test
    public void shouldSendCorrectRefundRequestToBank() {
        Long paymentId = 1L;
        String key = "refund-key-005";

        mockNewRefundRequest(paymentId, key);
        mockRefundBankSuccess(paymentId, key);

        ArgumentCaptor<BankRefundRequest> captor = ArgumentCaptor.forClass(BankRefundRequest.class);

        paymentService.refundPayment(paymentId, key);

        verify(bankClient).refund(captor.capture(), eq(key));

        assertEquals("capture-001", captor.getValue().getCaptureId());
        assertEquals(1000L, captor.getValue().getAmount());
    }

    @Test
    public void shouldSaveRefundedPaymentWithCorrectProcessingToken() {
        Long paymentId = 1L;
        String key = "refund-key-006";

        mockNewRefundRequest(paymentId, key);
        mockRefundBankSuccess(paymentId, key);

        paymentService.refundPayment(paymentId, key);

        verify(paymentPersistenceService).saveRefundedPayment(
                paymentId,
                refundBankResponse,
                refundRecord,
                refundProcessingToken);
    }

    @Test
    public void shouldReturnStoredResponseForCompletedRefund() throws Exception {
        Long paymentId = 1L;
        String key = "refund-key-007";
        String hash = RequestHash.generateHash(paymentId);

        refundRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        refundRecord.complete("{\"refundId\":\"refund-001\"}");

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(refundRecord));
        when(objectMapper.readValue(anyString(), eq(RefundPaymentResponse.class))).thenReturn(refundResponse);

        RefundPaymentResponse response = paymentService.refundPayment(paymentId, key);

        assertEquals(refundResponse, response);
    }

    @Test
    public void shouldRejectRefundWhenIdempotencyKeyBelongsToAnotherOperation() {
        Long paymentId = 1L;
        String key = "refund-key-008";

        IdempotencyRecord record = new IdempotencyRecord(key, OperationType.CAPTURE, RequestHash.generateHash(paymentId));

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));

        assertThrows(IllegalArgumentException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldRejectRefundWhenRequestHashDoesNotMatch() {
        Long paymentId = 1L;
        String key = "refund-key-009";

        IdempotencyRecord record = new IdempotencyRecord(key, OperationType.REFUND, "different-hash");

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));

        assertThrows(IllegalArgumentException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldPropagateConflictWhenRefundRecoveryClaimIsRejected() {
        Long paymentId = 1L;
        String key = "refund-key-011";
        String hash = RequestHash.generateHash(paymentId);

        IdempotencyRecord record = new IdempotencyRecord(key, OperationType.REFUND, hash);

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));
        when(idempotencyService.claimRecovery(key)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldRecoverExpiredProcessingRefund() {
        Long paymentId = 1L;
        String key = "refund-key-012";
        String hash = RequestHash.generateHash(paymentId);

        IdempotencyRecord originalRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);

        UUID newToken = UUID.randomUUID();
        IdempotencyRecord recoveredRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        recoveredRecord.assignProcessingToken(newToken);

        payment = mock(Payment.class);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);
        when(payment.getAmount()).thenReturn(1000L);
        when(payment.getCaptureId()).thenReturn("capture-001");

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(originalRecord));
        when(idempotencyService.claimRecovery(key)).thenReturn(new RecoveryClaim(recoveredRecord, true));
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
        when(bankClient.refund(any(BankRefundRequest.class), eq(key))).thenReturn(refundBankResponse);

        when(paymentPersistenceService.saveRefundedPayment(paymentId, refundBankResponse, recoveredRecord, newToken))
                .thenReturn(refundResponse);

        RefundPaymentResponse response = paymentService.refundPayment(paymentId, key);

        assertEquals(refundResponse, response);
    }

    @Test
    public void shouldPropagateRefundRecoveryException() {
        Long paymentId = 1L;
        String key = "refund-key-013";
        String hash = RequestHash.generateHash(paymentId);

        IdempotencyRecord record = new IdempotencyRecord(key, OperationType.REFUND, hash);

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));
        when(idempotencyService.claimRecovery(key)).thenThrow(new IllegalStateException("Recovery failed"));

        assertThrows(IllegalStateException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldRestartFailedRefundAndRetry() {
        Long paymentId = 1L;
        String key = "refund-key-014";
        String hash = RequestHash.generateHash(paymentId);

        IdempotencyRecord failedRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        failedRecord.fail();

        UUID newToken = UUID.randomUUID();
        IdempotencyRecord restartedRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        restartedRecord.assignProcessingToken(newToken);

        payment = mock(Payment.class);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);
        when(payment.getAmount()).thenReturn(1000L);
        when(payment.getCaptureId()).thenReturn("capture-001");

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(failedRecord));
        when(idempotencyService.restartFailedRecord(key)).thenReturn(restartedRecord);
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
        when(bankClient.refund(any(BankRefundRequest.class), eq(key))).thenReturn(refundBankResponse);
        when(paymentPersistenceService.saveRefundedPayment(paymentId, refundBankResponse, restartedRecord, newToken))
                .thenReturn(refundResponse);

        RefundPaymentResponse response = paymentService.refundPayment(paymentId, key);

        assertEquals(refundResponse, response);
    }

    @Test
    public void shouldPropagateRestartFailedRefundException() {
        Long paymentId = 1L;
        String key = "refund-key-015";
        String hash = RequestHash.generateHash(paymentId);

        IdempotencyRecord failedRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        failedRecord.fail();

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(failedRecord));
        when(idempotencyService.restartFailedRecord(key)).thenThrow(new IllegalStateException("Restart failed"));

        assertThrows(IllegalStateException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldUseNewProcessingTokenWhenRetryingFailedRefund() {
        Long paymentId = 1L;
        String key = "refund-key-016";
        String hash = RequestHash.generateHash(paymentId);

        IdempotencyRecord failedRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        failedRecord.fail();

        UUID newToken = UUID.randomUUID();
        IdempotencyRecord restartedRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);
        restartedRecord.assignProcessingToken(newToken);

        payment = mock(Payment.class);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);
        when(payment.getAmount()).thenReturn(1000L);
        when(payment.getCaptureId()).thenReturn("capture-001");

        when(idempotencyRecordRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(failedRecord));
        when(idempotencyService.restartFailedRecord(key)).thenReturn(restartedRecord);
        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
        when(bankClient.refund(any(BankRefundRequest.class), eq(key))).thenReturn(refundBankResponse);
        when(paymentPersistenceService.saveRefundedPayment(paymentId, refundBankResponse, restartedRecord, newToken))
                .thenReturn(refundResponse);

        paymentService.refundPayment(paymentId, key);

        verify(paymentPersistenceService).saveRefundedPayment(paymentId, refundBankResponse, restartedRecord, newToken);
    }

    @Test
    public void shouldHandleConcurrentRefundRequestWhenRecordAlreadyExists() throws Exception {
        Long paymentId = 1L;
        String key = "refund-key-017";
        String hash = RequestHash.generateHash(paymentId);

        refundRecord = new IdempotencyRecord(key, OperationType.REFUND, hash);

        payment = mock(Payment.class);

        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(refundRecord));
        when(idempotencyService.createRecord(key, OperationType.REFUND, hash)).thenThrow(new DataIntegrityViolationException("Duplicate key"));
        when(objectMapper.readValue(anyString(), eq(RefundPaymentResponse.class))).thenReturn(refundResponse);

        refundRecord.complete("{\"refundId\":\"refund-001\"}");

        RefundPaymentResponse response = paymentService.refundPayment(paymentId, key);

        assertEquals(refundResponse, response);
    }

    @Test
    public void shouldPropagateWhenConcurrentRefundRecordCannotBeFound() {
        Long paymentId = 1L;
        String key = "refund-key-018";
        String hash = RequestHash.generateHash(paymentId);

        Payment payment = mock(Payment.class);

        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.CAPTURED);

        when(paymentRepository.findByIdWithLock(paymentId)).thenReturn(Optional.of(payment));

        when(idempotencyRecordRepository.findByIdempotencyKey(key))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.empty());
        when(idempotencyService.createRecord(key, OperationType.REFUND, hash)).thenThrow(new DataIntegrityViolationException("Duplicate key"));

        assertThrows(NoSuchElementException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldMarkRefundAsFailedWhenBankReturnsClientError() {
        Long paymentId = 1L;
        String key = "refund-key-019";

        mockNewRefundRequest(paymentId, key);

        when(bankClient.refund(any(BankRefundRequest.class), eq(key))).thenThrow(clientError(HttpStatus.BAD_REQUEST));

        assertThrows(HttpClientErrorException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldNotMarkRefundAsFailedWhenBankReturnsServerError() {
        Long paymentId = 1L;
        String key = "refund-key-020";

        mockNewRefundRequest(paymentId, key);

        when(bankClient.refund(any(BankRefundRequest.class), eq(key))).thenThrow(serverError(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(HttpServerErrorException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldNotMarkRefundAsFailedWhenBankRequestTimesOut() {
        Long paymentId = 1L;
        String key = "refund-key-021";

        mockNewRefundRequest(paymentId, key);

        when(bankClient.refund(any(BankRefundRequest.class), eq(key))).thenThrow(new ResourceAccessException("Connection timed out"));

        assertThrows(ResourceAccessException.class, () -> paymentService.refundPayment(paymentId, key));
    }

    @Test
    public void shouldPropagateRefundPersistenceExceptionAfterSuccessfulBankRefund() {
        Long paymentId = 1L;
        String key = "refund-key-022";

        mockNewRefundRequest(paymentId, key);

        when(bankClient.refund(any(BankRefundRequest.class), eq(key))).thenReturn(refundBankResponse);

        when(paymentPersistenceService.saveRefundedPayment(
                eq(paymentId),
                eq(refundBankResponse),
                eq(refundRecord),
                eq(refundProcessingToken)))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(RuntimeException.class, () -> paymentService.refundPayment(paymentId, key));
    }

}