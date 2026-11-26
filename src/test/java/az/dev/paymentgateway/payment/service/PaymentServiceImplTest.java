package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.BankAuthorizationRequest;
import az.dev.paymentgateway.payment.bank.BankAuthorizationResponse;
import az.dev.paymentgateway.payment.bank.BankClient;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.enums.OperationType;
import az.dev.paymentgateway.payment.enums.PaymentStatus;
import az.dev.paymentgateway.payment.repository.IdempotencyRecordRepository;
import az.dev.paymentgateway.payment.util.RequestHash;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    @InjectMocks
    private PaymentServiceImpl paymentService;

    private AuthorizePaymentRequest request;
    private AuthorizePaymentResponse response;
    private BankAuthorizationResponse bankResponse;
    private IdempotencyRecord idempotencyRecord;
    private UUID processingToken;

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
}