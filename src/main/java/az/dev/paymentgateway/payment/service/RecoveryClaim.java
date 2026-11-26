package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.entity.IdempotencyRecord;

public record RecoveryClaim(IdempotencyRecord idempotencyRecord, boolean paymentExists) {
}
