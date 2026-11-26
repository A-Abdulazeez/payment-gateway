package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.bank.BankAuthorizationResponse;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.entity.IdempotencyRecord;

import java.util.UUID;

public interface PaymentPersistenceService {

    AuthorizePaymentResponse saveAuthorizedPayment(AuthorizePaymentRequest request, BankAuthorizationResponse bankAuthorizationResponse, IdempotencyRecord idempotencyRecord, UUID processingToken);
    AuthorizePaymentResponse recoverAuthorizedPayment(IdempotencyRecord idempotencyRecord, UUID processingToken);
}
