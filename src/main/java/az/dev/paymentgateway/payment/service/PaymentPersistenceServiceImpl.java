package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.BankAuthorizationResponse;
import az.dev.paymentgateway.payment.bank.BankCaptureResponse;
import az.dev.paymentgateway.payment.bank.BankRefundResponse;
import az.dev.paymentgateway.payment.bank.BankVoidResponse;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.CapturePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.RefundPaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.VoidPaymentResponse;
import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import az.dev.paymentgateway.payment.entity.Payment;
import az.dev.paymentgateway.payment.entity.PaymentHistory;
import az.dev.paymentgateway.payment.enums.PaymentStatus;
import az.dev.paymentgateway.payment.repository.IdempotencyRecordRepository;
import az.dev.paymentgateway.payment.repository.PaymentHistoryRepository;
import az.dev.paymentgateway.payment.repository.PaymentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static az.dev.paymentgateway.payment.util.Mapper.map;

@Service
public class PaymentPersistenceServiceImpl implements PaymentPersistenceService {

    private final PaymentRepository paymentRepository;
    private final PaymentHistoryRepository paymentHistoryRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final ObjectMapper objectMapper;

    public PaymentPersistenceServiceImpl(PaymentRepository paymentRepository, PaymentHistoryRepository paymentHistoryRepository, IdempotencyRecordRepository idempotencyRecordRepository , ObjectMapper objectMapper) {
        this.paymentRepository = paymentRepository;
        this.paymentHistoryRepository = paymentHistoryRepository;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.objectMapper = objectMapper;
    }


    @Override
    @Transactional
    public AuthorizePaymentResponse saveAuthorizedPayment(AuthorizePaymentRequest request, BankAuthorizationResponse bankAuthorizationResponse, IdempotencyRecord idempotencyRecord, UUID processingToken) {
        IdempotencyRecord lockedIdempotencyRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyRecord.getIdempotencyKey()).orElseThrow();

        if (!processingToken.equals(lockedIdempotencyRecord.getProcessingToken())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }

        Payment payment = Payment.createAuthorized(
                request.getCustomerId(),
                request.getOrderId(),
                bankAuthorizationResponse.getAmount(),
                bankAuthorizationResponse.getCurrency(),
                bankAuthorizationResponse.getAuthorizationId()
        );

        Payment savedPayment = paymentRepository.save(payment);
        lockedIdempotencyRecord.attachPayment(savedPayment);

        PaymentHistory paymentHistory = new PaymentHistory(savedPayment, null, PaymentStatus.AUTHORIZED);
        paymentHistoryRepository.save(paymentHistory);

        AuthorizePaymentResponse authorizePaymentResponse = map(savedPayment);

        String authorizePaymentResponseJson = objectMapper.writeValueAsString(authorizePaymentResponse);
        lockedIdempotencyRecord.complete(authorizePaymentResponseJson);
        idempotencyRecordRepository.save(lockedIdempotencyRecord);

        return authorizePaymentResponse;
    }

    @Override
    @Transactional
    public AuthorizePaymentResponse recoverAuthorizedPayment(IdempotencyRecord idempotencyRecord, UUID processingToken) {
        IdempotencyRecord lockedIdempotencyRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyRecord.getIdempotencyKey()).orElseThrow();

        if (!processingToken.equals(lockedIdempotencyRecord.getProcessingToken())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }

        Payment payment = lockedIdempotencyRecord.getPayment();
        if (payment == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        AuthorizePaymentResponse authorizePaymentResponse = map(payment);

        String  authorizePaymentResponseJson = objectMapper.writeValueAsString(authorizePaymentResponse);
        lockedIdempotencyRecord.complete(authorizePaymentResponseJson);
        idempotencyRecordRepository.save(lockedIdempotencyRecord);

        return authorizePaymentResponse;
    }

    @Override
    @Transactional
    public CapturePaymentResponse saveCapturedPayment(Long paymentId, BankCaptureResponse bankCaptureResponse, IdempotencyRecord idempotencyRecord, UUID processingToken) {
        Payment lockedPayment = paymentRepository.findByIdWithLock(paymentId).orElseThrow();
        IdempotencyRecord lockedIdempotencyRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyRecord.getIdempotencyKey()).orElseThrow();
        if (!processingToken.equals(lockedIdempotencyRecord.getProcessingToken())) throw new ResponseStatusException(HttpStatus.CONFLICT);

        lockedPayment.markCaptured(bankCaptureResponse.getCaptureId());
        PaymentHistory paymentHistory = new PaymentHistory(
                lockedPayment,
                PaymentStatus.AUTHORIZED,
                PaymentStatus.CAPTURED
        );
        paymentHistoryRepository.save(paymentHistory);

        CapturePaymentResponse response = map(lockedPayment, bankCaptureResponse);
        String serializeResponseToJson = objectMapper.writeValueAsString(response);
        lockedIdempotencyRecord.complete(serializeResponseToJson);
        idempotencyRecordRepository.save(lockedIdempotencyRecord);

        return response;
    }

    @Override
    @Transactional
    public VoidPaymentResponse saveVoidedPayment(Long paymentId, BankVoidResponse bankVoidResponse, IdempotencyRecord idempotencyRecord, UUID processingToken) {
        Payment lockedPayment = paymentRepository.findByIdWithLock(paymentId).orElseThrow();
        IdempotencyRecord lockedIdempotencyRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyRecord.getIdempotencyKey()).orElseThrow();
        if (!processingToken.equals(lockedIdempotencyRecord.getProcessingToken())) throw new ResponseStatusException(HttpStatus.CONFLICT);

        lockedPayment.markVoided(bankVoidResponse.getVoidId());
        PaymentHistory paymentHistory = new PaymentHistory(
                lockedPayment,
                PaymentStatus.AUTHORIZED,
                PaymentStatus.VOIDED
        );
        paymentHistoryRepository.save(paymentHistory);

        VoidPaymentResponse response = map(lockedPayment, bankVoidResponse);
        String serializeResponseToJson = objectMapper.writeValueAsString(response);
        lockedIdempotencyRecord.complete(serializeResponseToJson);
        idempotencyRecordRepository.save(lockedIdempotencyRecord);

        return response;
    }

    @Override
    @Transactional
    public RefundPaymentResponse saveRefundedPayment(Long paymentId, BankRefundResponse bankRefundResponse, IdempotencyRecord idempotencyRecord, UUID processingToken) {
        Payment lockedPayment = paymentRepository.findByIdWithLock(paymentId).orElseThrow();
        IdempotencyRecord lockedRecord = idempotencyRecordRepository.findByIdempotencyKeyLock(idempotencyRecord.getIdempotencyKey()).orElseThrow();
        if (!processingToken.equals(lockedRecord.getProcessingToken())) throw new ResponseStatusException(HttpStatus.CONFLICT);

        lockedPayment.markRefunded(bankRefundResponse.getRefundId());
        PaymentHistory paymentHistory =  new PaymentHistory(
                lockedPayment,
                PaymentStatus.CAPTURED,
                PaymentStatus.REFUNDED );
        paymentHistoryRepository.save(paymentHistory);

        RefundPaymentResponse response = map(lockedPayment, bankRefundResponse);
        String serializeResponseToJson = objectMapper.writeValueAsString(response);
        lockedRecord.complete(serializeResponseToJson);
        idempotencyRecordRepository.save(lockedRecord);

        return response;
    }
}
