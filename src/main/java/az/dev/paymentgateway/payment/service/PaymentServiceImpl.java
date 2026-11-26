package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.BankAuthorizationRequest;
import az.dev.paymentgateway.payment.bank.BankAuthorizationResponse;
import az.dev.paymentgateway.payment.bank.BankClient;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.enums.IdempotencyStatus;
import az.dev.paymentgateway.payment.enums.OperationType;
import az.dev.paymentgateway.payment.repository.IdempotencyRecordRepository;
import az.dev.paymentgateway.payment.util.RequestHash;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.UUID;

import static az.dev.paymentgateway.payment.util.Mapper.map;

@Service
public class PaymentServiceImpl implements PaymentService {

    private final BankClient bankClient;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final ObjectMapper objectMapper;
    private final PaymentPersistenceService paymentPersistenceService;
    private final IdempotencyService idempotencyService;

    public PaymentServiceImpl(BankClient bankClient, IdempotencyRecordRepository idempotencyRecordRepository, ObjectMapper objectMapper, PaymentPersistenceService paymentPersistenceService, IdempotencyService idempotencyService) {
        this.bankClient = bankClient;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.objectMapper = objectMapper;
        this.paymentPersistenceService = paymentPersistenceService;
        this.idempotencyService = idempotencyService;
    }


    @Override
    public AuthorizePaymentResponse authorizePayment(AuthorizePaymentRequest request) {
        String requestHash = RequestHash.generateHash(request);
        Optional<IdempotencyRecord> existingRecord = idempotencyRecordRepository.findByIdempotencyKey(request.getIdempotencyKey());

        BankAuthorizationRequest bankAuthorizationRequest = map(request);

        if  (existingRecord.isPresent()) {
            return handleExistingRecord(request, existingRecord.get(), requestHash, bankAuthorizationRequest);
        }


        IdempotencyRecord newIdempotencyRecord;

        try {
            newIdempotencyRecord = idempotencyService.createRecord(request.getIdempotencyKey(), OperationType.AUTHORIZE, requestHash);
        }

        catch (DataIntegrityViolationException e) {
            IdempotencyRecord concurrentRecord = idempotencyRecordRepository.findByIdempotencyKey(request.getIdempotencyKey()).orElseThrow();

            return handleExistingRecord(request, concurrentRecord, requestHash, bankAuthorizationRequest);
        }

        return executeAuthorization(request, bankAuthorizationRequest, newIdempotencyRecord, newIdempotencyRecord.getProcessingToken());
    }


    private AuthorizePaymentResponse handleExistingRecord(AuthorizePaymentRequest request, IdempotencyRecord existIdempotencyRecord, String requestHash, BankAuthorizationRequest bankAuthorizationRequest) {
        if (!requestHash.equals(existIdempotencyRecord.getRequestHash())) {
            throw new IllegalArgumentException("Idempotency key is being used with a different request");
        }

        if (existIdempotencyRecord.getStatus() == IdempotencyStatus.COMPLETED) {
            try {
                return objectMapper.readValue(
                        existIdempotencyRecord.getResponse(),
                        AuthorizePaymentResponse.class
                );
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        if (existIdempotencyRecord.getStatus() == IdempotencyStatus.PROCESSING) {
            RecoveryClaim recoveryClaimed = idempotencyService.claimRecovery(request.getIdempotencyKey());
            if (recoveryClaimed.paymentExists()) {
                return paymentPersistenceService.recoverAuthorizedPayment(recoveryClaimed.idempotencyRecord(), recoveryClaimed.idempotencyRecord().getProcessingToken());
            }
            return executeAuthorization(request, bankAuthorizationRequest, recoveryClaimed.idempotencyRecord(), recoveryClaimed.idempotencyRecord().getProcessingToken());

        }

        if (existIdempotencyRecord.getStatus() == IdempotencyStatus.FAILED) {
            IdempotencyRecord restartFailedRecord = idempotencyService.restartFailedRecord(existIdempotencyRecord.getIdempotencyKey());

            return executeAuthorization(request, bankAuthorizationRequest, restartFailedRecord, restartFailedRecord.getProcessingToken());
        }


        throw new IllegalStateException("Unsupported idempotency status");
    }

    private AuthorizePaymentResponse executeAuthorization(AuthorizePaymentRequest request, BankAuthorizationRequest bankAuthorizationRequest, IdempotencyRecord idempotencyRecord, UUID processingToken) {
        BankAuthorizationResponse bankAuthorizationResponse;

        try {
            bankAuthorizationResponse = bankClient.authorize(bankAuthorizationRequest, request.getIdempotencyKey());
        }
        catch (HttpClientErrorException exception) {
            idempotencyService.failProcessing(idempotencyRecord.getIdempotencyKey(), processingToken);
            throw exception;
        }
        catch (HttpServerErrorException | ResourceAccessException exception) {
            throw exception;
        }

        return paymentPersistenceService.saveAuthorizedPayment(request, bankAuthorizationResponse, idempotencyRecord, processingToken);
    }
}
