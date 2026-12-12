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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;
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
    private final PaymentRepository paymentRepository;

    public PaymentServiceImpl(BankClient bankClient, IdempotencyRecordRepository idempotencyRecordRepository, ObjectMapper objectMapper, PaymentPersistenceService paymentPersistenceService, IdempotencyService idempotencyService, PaymentRepository paymentRepository) {
        this.bankClient = bankClient;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.objectMapper = objectMapper;
        this.paymentPersistenceService = paymentPersistenceService;
        this.idempotencyService = idempotencyService;
        this.paymentRepository = paymentRepository;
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

    @Override
    public CapturePaymentResponse capturePayment(Long paymentId, CapturePaymentRequest request, String idempotencyKey) {
        String requestHash = RequestHash.generateHash(request, paymentId);
        Optional<IdempotencyRecord> existingRecord = idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey);

        if (existingRecord.isPresent()) {
            return handleExistingCaptureRecord(paymentId, existingRecord.get(), requestHash, request);
        }

        Payment payment = paymentRepository.findById(paymentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));

        if (payment.getPaymentStatus() != PaymentStatus.AUTHORIZED) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not authorized");
        if (!request.amount().equals(payment.getAmount())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment amount is incorrect");

        IdempotencyRecord idempotencyRecord;
        try {
            idempotencyRecord = idempotencyService.createRecord(idempotencyKey, OperationType.CAPTURE, requestHash);

        }
        catch (DataIntegrityViolationException e) {
            IdempotencyRecord concurrentRecord = idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey).orElseThrow();

            return handleExistingCaptureRecord(paymentId, concurrentRecord, requestHash, request);
        }

        return executeCapture(paymentId, request, idempotencyRecord.getProcessingToken(), idempotencyRecord);
    }

    @Override
    public VoidPaymentResponse voidPayment(Long paymentId, String idempotencyKey) {
        String requestHash = RequestHash.generateHash(paymentId);
        Optional<IdempotencyRecord> idempotencyRecord = idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey);

        if (idempotencyRecord.isPresent()) {
            return handleExistingVoidRecord(paymentId, idempotencyRecord.get(), requestHash);
        }

        Payment payment =  paymentRepository.findByIdWithLock(paymentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        if (payment.getPaymentStatus() != PaymentStatus.AUTHORIZED) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not authorized");

        IdempotencyRecord newRecord;
        try {
            newRecord = idempotencyService.createRecord(
                    idempotencyKey, OperationType.VOID, requestHash);
        } catch (DataIntegrityViolationException e) {
            IdempotencyRecord concurrentRecord =
                    idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey)
                            .orElseThrow();

            return handleExistingVoidRecord(paymentId, concurrentRecord, requestHash);
        }

        return executeVoid(paymentId, newRecord.getProcessingToken(), newRecord);
    }

    @Override
    public RefundPaymentResponse refundPayment(Long paymentId, String idempotencyKey) {
        String requestHash = RequestHash.generateHash(paymentId);
        Optional<IdempotencyRecord> idempotencyRecord = idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey);

        if (idempotencyRecord.isPresent()) {
            return handleExistingRefundRecord(paymentId, idempotencyRecord.get(), requestHash);
        }

        Payment payment = paymentRepository.findByIdWithLock(paymentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        if (payment.getPaymentStatus() != PaymentStatus.CAPTURED) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not captured");

        IdempotencyRecord newRecord;
        try {
            newRecord = idempotencyService.createRecord(idempotencyKey, OperationType.REFUND, requestHash);
        }
        catch (DataIntegrityViolationException e) {
            IdempotencyRecord concurrentRecord = idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey).orElseThrow();

            return handleExistingRefundRecord(paymentId, concurrentRecord, requestHash);
        }

        return executeRefund(paymentId, newRecord.getProcessingToken(), newRecord);
    }



    private RefundPaymentResponse handleExistingRefundRecord(Long paymentId, IdempotencyRecord idempotencyRecord, String requestHash) {
        if (idempotencyRecord.getOperationType() != OperationType.REFUND) throw new IllegalArgumentException("Idempotency key belongs to a different operation");
        if (!requestHash.equals(idempotencyRecord.getRequestHash())) throw new IllegalArgumentException("Idempotency key is being used with a different request");

        if (idempotencyRecord.getStatus() == IdempotencyStatus.COMPLETED) {
            try {
                return objectMapper.readValue(idempotencyRecord.getResponse(), RefundPaymentResponse.class);
            }
            catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        if (idempotencyRecord.getStatus() == IdempotencyStatus.PROCESSING) {
            RecoveryClaim recoveryClaim = idempotencyService.claimRecovery(idempotencyRecord.getIdempotencyKey());
            IdempotencyRecord recoveredRecord = recoveryClaim.idempotencyRecord();
            UUID processingToken = recoveredRecord.getProcessingToken();

            return executeRefund(paymentId, processingToken, recoveredRecord);
        }

        if  (idempotencyRecord.getStatus() == IdempotencyStatus.FAILED) {
            IdempotencyRecord restartRecord = idempotencyService.restartFailedRecord(idempotencyRecord.getIdempotencyKey());
            UUID processingToken = restartRecord.getProcessingToken();
            return executeRefund(paymentId, processingToken, restartRecord);
        }

        throw new IllegalStateException("Unsupported idempotency status");
    }

    private VoidPaymentResponse handleExistingVoidRecord(Long paymentId, IdempotencyRecord idempotencyRecord, String requestHash) {
        if (idempotencyRecord.getOperationType() != OperationType.VOID) throw new IllegalArgumentException("Idempotency key belongs to a different operation");
        if (!requestHash.equals(idempotencyRecord.getRequestHash())) throw new IllegalArgumentException("Idempotency key is being used with a different request");

        if (idempotencyRecord.getStatus() == IdempotencyStatus.COMPLETED) {

            try {
                return objectMapper.readValue(idempotencyRecord.getResponse(), VoidPaymentResponse.class);
            }
            catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        if (idempotencyRecord.getStatus() == IdempotencyStatus.PROCESSING) {
            RecoveryClaim recoveryClaim = idempotencyService.claimRecovery(idempotencyRecord.getIdempotencyKey());
            IdempotencyRecord recoveredRecord = recoveryClaim.idempotencyRecord();
            UUID processingToken = recoveredRecord.getProcessingToken();

            return executeVoid(paymentId, processingToken, recoveredRecord);
        }

        if  (idempotencyRecord.getStatus() == IdempotencyStatus.FAILED) {
            IdempotencyRecord restartRecord = idempotencyService.restartFailedRecord(idempotencyRecord.getIdempotencyKey());
            UUID processingToken = restartRecord.getProcessingToken();
            return executeVoid(paymentId, processingToken, restartRecord);
        }

        throw new IllegalStateException("Unsupported idempotency status");
    }


    private CapturePaymentResponse handleExistingCaptureRecord(Long paymentId, IdempotencyRecord idempotencyRecord, String requestHash, CapturePaymentRequest capturePaymentRequest) {
        if (idempotencyRecord.getOperationType() != OperationType.CAPTURE) throw new IllegalArgumentException("Idempotency key belongs to a different operation");

        if (!requestHash.equals(idempotencyRecord.getRequestHash())) {
            throw new IllegalArgumentException("Idempotency key is being used with a different request");
        }

        if (idempotencyRecord.getStatus() == IdempotencyStatus.COMPLETED) {
            try {
                return objectMapper.readValue(idempotencyRecord.getResponse(), CapturePaymentResponse.class);
            } catch (Exception e) {
            throw new IllegalStateException(e);
            }
        }

        if (idempotencyRecord.getStatus() == IdempotencyStatus.PROCESSING) {
            RecoveryClaim recoveryClaim = idempotencyService.claimRecovery(idempotencyRecord.getIdempotencyKey());
            IdempotencyRecord recoveredRecord = recoveryClaim.idempotencyRecord();
            UUID processingToken = recoveredRecord.getProcessingToken();

            return executeCapture(paymentId, capturePaymentRequest, processingToken, recoveredRecord);
        }

        if (idempotencyRecord.getStatus() == IdempotencyStatus.FAILED) {
            IdempotencyRecord restartIdempotencyRecord = idempotencyService.restartFailedRecord(idempotencyRecord.getIdempotencyKey());
            UUID processingToken = restartIdempotencyRecord.getProcessingToken();
            return executeCapture(paymentId, capturePaymentRequest, processingToken, restartIdempotencyRecord);

        }

        throw new IllegalStateException("Unsupported idempotency status");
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

    private CapturePaymentResponse executeCapture(Long paymentId, CapturePaymentRequest request, UUID processingToken, IdempotencyRecord idempotencyRecord) {
        Payment payment = paymentRepository.findById(paymentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        if (payment.getPaymentStatus() != PaymentStatus.AUTHORIZED) throw new  ResponseStatusException(HttpStatus.CONFLICT , "Payment is not authorized");

        BankCaptureRequest bankCaptureRequest = new BankCaptureRequest();
        bankCaptureRequest.setAmount(request.amount());
        bankCaptureRequest.setAuthorizationId(payment.getAuthorizationId());

        BankCaptureResponse bankCaptureResponse;
        try {
            bankCaptureResponse = bankClient.capture(bankCaptureRequest, idempotencyRecord.getIdempotencyKey());
        }
        catch (HttpClientErrorException exception) {
            idempotencyService.failProcessing(idempotencyRecord.getIdempotencyKey(), processingToken);
            throw exception;
        }
        catch (HttpServerErrorException | ResourceAccessException exception) {
            throw exception;
        }

        return paymentPersistenceService.saveCapturedPayment(paymentId, bankCaptureResponse, idempotencyRecord, processingToken);
    }

    private VoidPaymentResponse executeVoid(Long paymentId, UUID processingToken, IdempotencyRecord idempotencyRecord) {
        Payment payment = paymentRepository.findById(paymentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        if (payment.getPaymentStatus() != PaymentStatus.AUTHORIZED)  throw new  ResponseStatusException(HttpStatus.CONFLICT , "Payment is not authorized");

        BankVoidRequest bankVoidRequest = new BankVoidRequest(payment.getAuthorizationId());

        BankVoidResponse bankVoidResponse;
        try {
            bankVoidResponse = bankClient.voidPayment(bankVoidRequest, idempotencyRecord.getIdempotencyKey());
        }
        catch (HttpClientErrorException exception){
            idempotencyService.failProcessing(idempotencyRecord.getIdempotencyKey(), processingToken);
            throw exception;
        }

        catch (HttpServerErrorException | ResourceAccessException exception) {
            throw exception;
        }
        return paymentPersistenceService.saveVoidedPayment(paymentId, bankVoidResponse, idempotencyRecord, processingToken);
    }

    private RefundPaymentResponse executeRefund(Long paymentId, UUID processingToken, IdempotencyRecord idempotencyRecord) {
        Payment payment = paymentRepository.findById(paymentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        if (payment.getPaymentStatus() != PaymentStatus.CAPTURED) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not captured");

        BankRefundRequest bankRefundRequest = new BankRefundRequest();
        bankRefundRequest.setAmount(payment.getAmount());
        bankRefundRequest.setCaptureId(payment.getCaptureId());

        BankRefundResponse bankRefundResponse;

        try {
            bankRefundResponse = bankClient.refund(bankRefundRequest, idempotencyRecord.getIdempotencyKey());
        }
        catch (HttpClientErrorException exception){
            idempotencyService.failProcessing(idempotencyRecord.getIdempotencyKey(), processingToken);
            throw exception;
        }

        catch (HttpServerErrorException | ResourceAccessException exception) {
            throw exception;
        }
        return paymentPersistenceService.saveRefundedPayment(paymentId, bankRefundResponse, idempotencyRecord, processingToken);
    }
}
