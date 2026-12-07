package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.entity.Payment;
import az.dev.paymentgateway.payment.enums.IdempotencyStatus;
import az.dev.paymentgateway.payment.enums.OperationType;
import az.dev.paymentgateway.payment.repository.IdempotencyRecordRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class IdempotencyServiceImplTest {

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @InjectMocks
    private IdempotencyServiceImpl idempotencyService;

    private IdempotencyRecord idempotencyRecord;
    private UUID processingToken;

    @BeforeEach
    public void setUp() {
        processingToken = UUID.randomUUID();
        idempotencyRecord = new IdempotencyRecord("auth-key-001", OperationType.AUTHORIZE, "request-hash");
        idempotencyRecord.assignProcessingToken(processingToken);
    }

    private void mockLockedRecord() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock("auth-key-001"))
                .thenReturn(Optional.of(idempotencyRecord));
    }

    private void expireProcessingRecord() throws Exception {
        Field field = IdempotencyRecord.class.getDeclaredField("processingStartedAt");
        field.setAccessible(true);
        field.set(idempotencyRecord, Instant.now().minusSeconds(120));
    }

    private IdempotencyRecord createCaptureRecord(String key) {
        IdempotencyRecord record = new IdempotencyRecord(key, OperationType.CAPTURE, "capture-hash");
        record.assignProcessingToken(UUID.randomUUID());
        return record;
    }


    @Test
    public void shouldCreateIdempotencyRecordSuccessfully() {
        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        IdempotencyRecord result = idempotencyService.createRecord("auth-key-001", OperationType.AUTHORIZE, "request-hash");

        assertNotNull(result);
        assertEquals("auth-key-001", result.getIdempotencyKey());
        assertEquals(OperationType.AUTHORIZE, result.getOperationType());
        assertEquals("request-hash", result.getRequestHash());
        assertEquals(IdempotencyStatus.PROCESSING, result.getStatus());
        assertNotNull(result.getProcessingToken());
    }

    @Test
    public void shouldAssignUniqueProcessingTokenWhenCreatingRecord() {
        IdempotencyRecord first = idempotencyService.createRecord("key-001", OperationType.AUTHORIZE, "hash-001");

        IdempotencyRecord second = idempotencyService.createRecord("key-002", OperationType.AUTHORIZE, "hash-002");

        assertNotNull(first.getProcessingToken());
        assertNotNull(second.getProcessingToken());
        assertNotEquals(first.getProcessingToken(), second.getProcessingToken());
    }

    @Test
    public void shouldPropagateRepositoryExceptionWhenCreatingRecord() {
        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(RuntimeException.class, () -> idempotencyService.createRecord("auth-key-001", OperationType.AUTHORIZE, "request-hash"));
    }

    @Test
    public void shouldClaimExpiredRecordWithoutPayment() throws Exception {
        expireProcessingRecord();
        mockLockedRecord();

        RecoveryClaim result = idempotencyService.claimRecovery("auth-key-001");

        assertNotNull(result);
        assertSame(idempotencyRecord, result.idempotencyRecord());
        assertFalse(result.paymentExists());

        assertEquals(IdempotencyStatus.PROCESSING, idempotencyRecord.getStatus());
        assertNotNull(idempotencyRecord.getProcessingToken());
        assertNotEquals(processingToken, idempotencyRecord.getProcessingToken());
    }

    @Test
    public void shouldClaimExpiredRecordWithPayment() throws Exception {
        expireProcessingRecord();

        Payment payment = Payment.createAuthorized(
                "customer-001",
                "order-001",
                1000L,
                "USD",
                "auth-001"
        );

        idempotencyRecord.attachPayment(payment);
        mockLockedRecord();

        RecoveryClaim result = idempotencyService.claimRecovery("auth-key-001");

        assertTrue(result.paymentExists());
        assertSame(idempotencyRecord, result.idempotencyRecord());
    }

    @Test
    public void shouldRejectRecoveryWhenRecordHasNotExpired() throws Exception {
        mockLockedRecord();

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> idempotencyService.claimRecovery("auth-key-001"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldRejectRecoveryWhenRecordIsFailed() throws Exception {
        expireProcessingRecord();
        idempotencyRecord.fail();
        mockLockedRecord();

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> idempotencyService.claimRecovery("auth-key-001"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldRejectRecoveryWhenRecordIsCompleted() throws Exception {
        expireProcessingRecord();
        idempotencyRecord.complete("{}");
        mockLockedRecord();

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> idempotencyService.claimRecovery("auth-key-001"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldThrowWhenRecordDoesNotExistDuringRecovery() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock(anyString()))
                .thenReturn(Optional.empty());

        assertThrows(java.util.NoSuchElementException.class, () -> idempotencyService.claimRecovery("auth-key-001"));
    }

    @Test
    public void shouldPropagateRepositoryExceptionWhenClaimingRecovery() throws Exception {
        expireProcessingRecord();
        mockLockedRecord();

        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(RuntimeException.class, () -> idempotencyService.claimRecovery("auth-key-001"));
    }

    @Test
    public void shouldMarkRecordFailedWithCorrectProcessingToken() {
        mockLockedRecord();

        idempotencyService.failProcessing("auth-key-001", processingToken);

        assertEquals(IdempotencyStatus.FAILED, idempotencyRecord.getStatus());
    }

    @Test
    public void shouldRejectFailProcessingWithWrongToken() {
        mockLockedRecord();

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> idempotencyService.failProcessing("auth-key-001", UUID.randomUUID()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(IdempotencyStatus.PROCESSING, idempotencyRecord.getStatus());
    }

    @Test
    public void shouldThrowWhenRecordDoesNotExistDuringFailProcessing() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock(anyString()))
                .thenReturn(Optional.empty());

        assertThrows(java.util.NoSuchElementException.class, () -> idempotencyService.failProcessing("auth-key-001", processingToken));
    }

    @Test
    public void shouldPropagateRepositoryExceptionWhenFailingProcessing() {
        mockLockedRecord();

        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(RuntimeException.class, () -> idempotencyService.failProcessing("auth-key-001", processingToken));
    }

    @Test
    public void shouldRestartFailedRecordSuccessfully() {
        idempotencyRecord.fail();
        mockLockedRecord();

        IdempotencyRecord result = idempotencyService.restartFailedRecord("auth-key-001");

        assertSame(idempotencyRecord, result);
        assertEquals(IdempotencyStatus.PROCESSING, result.getStatus());
        assertNotNull(result.getProcessingToken());
        assertNotEquals(processingToken, result.getProcessingToken());
    }

    @Test
    public void shouldRejectRestartWhenRecordIsProcessing() {
        mockLockedRecord();

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> idempotencyService.restartFailedRecord("auth-key-001"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldRejectRestartWhenRecordIsCompleted() {
        idempotencyRecord.complete("{}");
        mockLockedRecord();

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> idempotencyService.restartFailedRecord("auth-key-001"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldThrowWhenRecordDoesNotExistDuringRestart() {
        when(idempotencyRecordRepository.findByIdempotencyKeyLock(anyString()))
                .thenReturn(Optional.empty());

        assertThrows(NoSuchElementException.class, () -> idempotencyService.restartFailedRecord("auth-key-001"));
    }

    @Test
    public void shouldPropagateRepositoryExceptionWhenRestartingFailedRecord() {
        idempotencyRecord.fail();
        mockLockedRecord();

        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(RuntimeException.class, () -> idempotencyService.restartFailedRecord("auth-key-001"));
    }

    @Test
    public void shouldCreateCaptureIdempotencyRecordSuccessfully() {
        when(idempotencyRecordRepository.save(any(IdempotencyRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        IdempotencyRecord result = idempotencyService.createRecord("capture-key-001", OperationType.CAPTURE, "capture-hash");

        assertNotNull(result);
        assertEquals(OperationType.CAPTURE, result.getOperationType());
        assertEquals("capture-key-001", result.getIdempotencyKey());
        assertEquals(IdempotencyStatus.PROCESSING, result.getStatus());
        assertNotNull(result.getProcessingToken());
    }

    @Test
    public void shouldClaimExpiredCaptureRecord() throws Exception {
        IdempotencyRecord record = createCaptureRecord("capture-key-002");

        Field field = IdempotencyRecord.class.getDeclaredField("processingStartedAt");
        field.setAccessible(true);
        field.set(record, Instant.now().minusSeconds(120));

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-002"))
                .thenReturn(Optional.of(record));

        UUID previousToken = record.getProcessingToken();

        RecoveryClaim result = idempotencyService.claimRecovery("capture-key-002");

        assertSame(record, result.idempotencyRecord());
        assertFalse(result.paymentExists());
        assertEquals(IdempotencyStatus.PROCESSING, record.getStatus());
        assertNotEquals(previousToken, record.getProcessingToken());

        verify(idempotencyRecordRepository).save(record);
    }

    @Test
    public void shouldRejectRecoveryWhenCaptureHasNotExpired() {
        IdempotencyRecord record = createCaptureRecord("capture-key-003");

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-003"))
                .thenReturn(Optional.of(record));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> idempotencyService.claimRecovery("capture-key-003"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    public void shouldRestartFailedCaptureRecordSuccessfully() {
        IdempotencyRecord record = createCaptureRecord("capture-key-004");
        record.fail();

        UUID previousToken = record.getProcessingToken();

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-004"))
                .thenReturn(Optional.of(record));

        IdempotencyRecord result = idempotencyService.restartFailedRecord("capture-key-004");

        assertSame(record, result);
        assertEquals(IdempotencyStatus.PROCESSING, result.getStatus());
        assertNotEquals(previousToken, result.getProcessingToken());
    }

    @Test
    public void shouldRejectRestartingProcessingCaptureRecord() {
        IdempotencyRecord record = createCaptureRecord("capture-key-005");

        when(idempotencyRecordRepository.findByIdempotencyKeyLock("capture-key-005"))
                .thenReturn(Optional.of(record));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> idempotencyService.restartFailedRecord("capture-key-005"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }
}
