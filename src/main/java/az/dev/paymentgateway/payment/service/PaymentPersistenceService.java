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

import java.util.UUID;

public interface PaymentPersistenceService {

    AuthorizePaymentResponse saveAuthorizedPayment(AuthorizePaymentRequest request, BankAuthorizationResponse bankAuthorizationResponse, IdempotencyRecord idempotencyRecord, UUID processingToken);
    AuthorizePaymentResponse recoverAuthorizedPayment(IdempotencyRecord idempotencyRecord, UUID processingToken);
    CapturePaymentResponse saveCapturedPayment(Long paymentId, BankCaptureResponse bankCaptureResponse, IdempotencyRecord idempotencyRecord, UUID processingToken);
    VoidPaymentResponse saveVoidedPayment(Long paymentId, BankVoidResponse bankVoidResponse, IdempotencyRecord idempotencyRecord, UUID processingToken);
    RefundPaymentResponse saveRefundedPayment(Long paymentId, BankRefundResponse  bankRefundResponse, IdempotencyRecord idempotencyRecord, UUID processingToken);
}
