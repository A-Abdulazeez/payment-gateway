package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.*;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.request.CapturePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.CapturePaymentResponse;
import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.entity.Payment;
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

    private IdempotencyRecord createCaptureRecord(String key, String hash) {
        IdempotencyRecord record = new IdempotencyRecord(
                key,
                OperationType.CAPTURE,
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

}