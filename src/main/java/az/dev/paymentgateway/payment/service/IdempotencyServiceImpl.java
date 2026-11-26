package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.enums.IdempotencyStatus;
import az.dev.paymentgateway.payment.enums.OperationType;
import az.dev.paymentgateway.payment.repository.IdempotencyRecordRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class IdempotencyServiceImpl implements IdempotencyService {

    private final IdempotencyRecordRepository idempotencyRecordRepository;

    public IdempotencyServiceImpl(IdempotencyRecordRepository idempotencyRecordRepository) {
        this.idempotencyRecordRepository = idempotencyRecordRepository;
    }

    @Transactional
    @Override
    public RecoveryClaim claimRecovery(String idempotencyKey) {
        IdempotencyRecord recoveredIdempotencyRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyKey).orElseThrow();
        if (recoveredIdempotencyRecord.getStatus() != IdempotencyStatus.PROCESSING) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (!recoveredIdempotencyRecord.isProcessingExpired()) throw new ResponseStatusException(HttpStatus.CONFLICT);

        boolean paymentExists =  recoveredIdempotencyRecord.getPayment() != null;

        recoveredIdempotencyRecord.restartProcessing();

        UUID token =  UUID.randomUUID();
        recoveredIdempotencyRecord.assignProcessingToken(token);
        idempotencyRecordRepository.save(recoveredIdempotencyRecord);

        return new RecoveryClaim(recoveredIdempotencyRecord, paymentExists);
    }

    @Transactional
    @Override
    public void failProcessing(String idempotencyKey, UUID processingToken){
        IdempotencyRecord idempotencyRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyKey).orElseThrow();
        if (!idempotencyRecord.getProcessingToken().equals(processingToken)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        idempotencyRecord.fail();
        idempotencyRecordRepository.save(idempotencyRecord);
    }

    @Transactional
    @Override
    public IdempotencyRecord createRecord(String idempotencyKey, OperationType operationType, String requestHash) {
        IdempotencyRecord idempotencyRecord = new  IdempotencyRecord(idempotencyKey, operationType, requestHash);
        UUID token =  UUID.randomUUID();
        idempotencyRecord.assignProcessingToken(token);
        idempotencyRecordRepository.save(idempotencyRecord);
        return idempotencyRecord;
    }

    @Transactional
    @Override
    public IdempotencyRecord restartFailedRecord(String idempotencyKey) {
        IdempotencyRecord idempotencyRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyKey).orElseThrow();
        if (idempotencyRecord.getStatus() == IdempotencyStatus.FAILED) {
            idempotencyRecord.restartProcessing();
            UUID token = UUID.randomUUID();
            idempotencyRecord.assignProcessingToken(token);
            idempotencyRecordRepository.save(idempotencyRecord);
            return idempotencyRecord;
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
}
