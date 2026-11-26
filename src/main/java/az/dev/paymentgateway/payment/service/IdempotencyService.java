package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.enums.OperationType;

import java.util.UUID;

public interface IdempotencyService {

    RecoveryClaim claimRecovery(String idempotencyKey);
    void failProcessing(String idempotencyKey, UUID processingToken);
    IdempotencyRecord createRecord(String idempotencyKey, OperationType operationType, String requestHash);
    IdempotencyRecord restartFailedRecord(String idempotencyKey);
}
