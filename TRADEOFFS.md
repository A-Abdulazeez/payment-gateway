# Technical Trade-offs and Design Decisions

## 1. Overview

This document records the important engineering decisions made during the development of the payment gateway, the reasoning behind them, and the trade-offs introduced by each decision.

The current implementation focuses on payment authorization, idempotency, safe retry handling, failure recovery, and consistent local persistence.

The goal was to understand and implement the problems that arise when a payment gateway communicates with an external banking service, especially when requests fail or responses are lost.

---

## 2. Monetary Amount Representation

**Decision:** Represent payment amounts as integer minor units instead of floating-point values.

**Reason:**
- Floating-point arithmetic can introduce precision errors.
- Integer values provide predictable monetary calculations.
- The mock bank accepts amounts in minor units.

**Trade-off:**

The current implementation uses USD cents. Supporting other currencies will require currency-specific minor-unit handling.

---

## 3. Idempotency Keys

**Decision:** Use a unique idempotency key for each payment authorization request.

**Problem:**

A client may retry a request because of a timeout, network interruption, or lost response. Without idempotency, the gateway could send the same authorization request to the bank more than once.

**Implementation:**

An `IdempotencyRecord` stores:
- Idempotency key
- Request hash
- Operation type
- Processing status
- Processing token
- Processing start time
- Serialized response
- Associated payment

The database enforces uniqueness on the idempotency key.

**Behaviour:**

- Same key and same payload: reuse the existing operation.
- Same key and different payload: reject the request.
- COMPLETED: return the stored response.
- PROCESSING: attempt recovery when eligible.
- FAILED: restart processing with a new processing token.

**Trade-off:**

This introduces additional database records and application logic. However, it prevents duplicate authorization attempts caused by repeated client requests.

---

## 4. Request Hashing

**Decision:** Use SHA-256 to generate a hash from relevant request fields.

The fields include:
- Card number
- Expiry month
- Expiry year
- Amount
- Order ID
- Customer ID

**Reason:**

An idempotency key should not be reusable with a different payment payload. The request hash allows the gateway to detect changes between repeated requests.

**Trade-off:**

SHA-256 is an unkeyed hash. For production, HMAC-SHA256 with a securely managed secret would provide stronger protection against offline guessing of predictable request data.

The hash is used for request comparison, not encryption.

---

## 5. Processing Tokens

**Decision:** Assign a UUID processing token to each processing attempt.

**Problem:**

A request that originally started processing may continue running after another request has claimed recovery.

Without ownership validation, the older request could overwrite the result produced by the newer attempt.

**Implementation:**

- A new processing record receives a UUID token.
- A recovery attempt receives a new token.
- Persistence operations verify that the supplied token still matches the record.
- Failure updates also verify processing ownership.

**Trade-off:**

This adds ownership checks to the persistence and failure-handling logic, but prevents stale processing attempts from modifying records after losing ownership.

---

## 6. Pessimistic Locking

**Decision:** Use pessimistic write locking when accessing idempotency records for critical state transitions.

**Implementation:**

The repository uses `PESSIMISTIC_WRITE` through a dedicated query:

`findByIdempotencyKeyLock`

**Reason:**

Two concurrent requests must not independently claim or update the same idempotency record.

The database lock serializes competing operations on that record.

**Alternative:**

Optimistic locking with a version field could detect conflicting updates when transactions commit.

**Trade-off:**

Pessimistic locking provides direct protection during critical updates but can reduce concurrency when multiple requests contend for the same record. Transactions must therefore remain short.

---

## 7. Recovery Timeout

**Decision:** Allow recovery of a PROCESSING record only after one minute.

**Reason:**

A bank request may still be executing because of network latency or temporary service issues. Recovering too early could interfere with an operation that has not finished.

**Implementation:**

The `isProcessingExpired()` method compares the processing timestamp with the current time and checks whether at least one minute has elapsed.

**Trade-off:**

One minute is a fixed implementation choice. A production system should make the threshold configurable and align it with external request timeouts and expected bank processing duration.

---

## 8. External Bank Calls Outside Database Transactions

**Decision:** Keep external bank HTTP requests outside local database transactions.

**Reason:**

External HTTP calls can be slow or fail unexpectedly. Holding database transactions open while waiting for a bank response can cause unnecessary lock contention and long-running transactions.

**Implementation:**

The authorization flow communicates with the bank separately from the transactional persistence service.

After a successful bank response, local persistence is handled in a database transaction.

**Trade-off:**

The gateway and bank do not share a distributed transaction. The bank could successfully authorize a payment while the gateway fails to persist the result.

The recovery mechanism addresses this problem.

---

## 9. Handling Ambiguous Bank Failures

**Decision:** Treat network failures and server-side errors as potentially ambiguous outcomes.

**Problem:**

A timeout does not necessarily mean the bank rejected or failed to process the request. The bank may have completed the authorization but the gateway may not have received the response.

**Implementation:**

- `HttpServerErrorException` and `ResourceAccessException` leave the idempotency record in PROCESSING.
- The gateway does not immediately mark these requests FAILED.
- Recovery uses the same idempotency key when retrying the bank request.

**Reason:**

Retrying with a different key could cause another authorization.

**Trade-off:**

Some requests can remain PROCESSING until recovery is attempted. This requires an appropriate recovery process and operational monitoring in a production environment.

---

## 10. Bank-Side Idempotency

**Decision:** Forward the gateway's idempotency key to the bank through the `Idempotency-Key` HTTP header.

**Reason:**

Gateway-side idempotency alone is insufficient when the external bank may have already processed a request before a timeout occurs.

The bank must also recognize repeated requests.

**Implementation:**

The `BankClient` uses Spring's `RestClient` to communicate with the mock bank and forwards the same idempotency key.

**Trade-off:**

This depends on the external provider implementing idempotency correctly and retaining keys for an appropriate period.

The mock bank demonstrates this behaviour, but real provider guarantees would need to be verified.

---

## 11. Recovery Based on Existing Payment Persistence

**Decision:** Determine the recovery path based on whether a Payment has already been associated with the idempotency record.

**Implementation:**

The `claimRecovery` operation returns a `RecoveryClaim` containing:
- The recovered idempotency record
- A boolean indicating whether a Payment already exists

**Two recovery paths:**

**Payment already exists:**

The gateway recovers the existing Payment response instead of calling the bank again.

**Payment does not exist:**

The gateway retries the authorization request using the same idempotency key.

**Reason:**

The bank may have completed the authorization while the gateway failed during local persistence. Checking for an existing Payment helps distinguish this situation from one where the authorization still needs to be retried.

**Trade-off:**

The recovery process requires additional database checks and coordination between the idempotency service and payment persistence service.

---

## 12. Atomic Local Persistence

**Decision:** Persist the authorized Payment, its history entry, and the completed idempotency response inside one database transaction.

**Implementation:**

The `PaymentPersistenceServiceImpl` performs the following operations:

1. Lock the idempotency record.
2. Verify the processing token.
3. Create and save the authorized Payment.
4. Associate the Payment with the idempotency record.
5. Create the initial PaymentHistory entry.
6. Map the Payment to the response DTO.
7. Serialize the response.
8. Mark the idempotency record COMPLETED.
9. Save the completed record.

**Reason:**

These changes represent one logical operation and should not be partially committed.

**Trade-off:**

Local database changes are atomic, but a successful external bank operation cannot be rolled back by the local database transaction. That remains the responsibility of the idempotency and recovery design.

---

## 13. Serialized Response Storage

**Decision:** Store the serialized authorization response in the idempotency record.

**Reason:**

When a completed request is repeated, the gateway should return the original result rather than contact the bank again.

**Implementation:**

The response is serialized when the operation completes and deserialized when a completed request is replayed.

**Trade-off:**

Stored responses introduce serialization compatibility concerns. Changes to response DTOs or serialization formats may affect previously stored records.

A production implementation should consider response versioning and retention policies.

---

## 14. Separate Payment and Payment History Entities

**Decision:** Maintain Payment and PaymentHistory as separate entities.

**Reason:**

The Payment entity represents the current state of a payment, while PaymentHistory records its state transitions.

This separates the current payment state from its historical record.

**Current implementation:**

The authorization persistence flow records the initial transition:

`null → AUTHORIZED`

**Trade-off:**

Maintaining payment history introduces additional database writes. Payment state changes and their corresponding history records must remain consistent.

---

## 15. Failure Classification

**Decision:** Handle client-side HTTP errors differently from server-side and network failures.

**Current implementation:**

- `HttpClientErrorException`: mark the idempotency record FAILED and rethrow the exception.
- `HttpServerErrorException`: leave the record PROCESSING.
- `ResourceAccessException`: leave the record PROCESSING.

**Reason:**

Client errors generally indicate that the request was rejected, while server errors and network failures may leave the outcome uncertain.

**Trade-off:**

Not all 4xx responses necessarily represent permanent payment failures. For example, rate limits and conflict responses may require different handling.

A production implementation should classify provider-specific responses more precisely.

---

## 16. Mock Bank Integration

**Decision:** Use a separate mock bank service instead of integrating directly with a real banking provider.

**Reason:**

The mock bank allows the gateway to interact with an external service and experience realistic conditions without depending on a real bank.

The mock bank provides:
- Authorization, capture, void, and refund endpoints
- Idempotency support
- Simulated network latency
- Random server failures
- Payment state restrictions

**Trade-off:**

The mock bank cannot fully represent the behaviour, security requirements, availability guarantees, or integration constraints of a real banking provider.

The current gateway implementation focuses on authorization and its recovery behaviour; the existence of other mock bank endpoints does not mean those operations are implemented in the gateway.

---

## 17. Testing Strategy

**Decision:** Use JUnit and Mockito for service-level unit testing, alongside HTTP-level testing for the bank client.

**Tested areas include:**
- Idempotency key reuse
- Request hash mismatches
- Completed response replay
- Processing recovery
- Recovery eligibility
- Failed record restart
- Processing token ownership
- Payment persistence
- Payment history persistence
- Bank client requests and responses
- Error handling

**Confirmed test results:**

| Test class | Tests passed |
|---|---:|
| PaymentServiceImplTest | 21 |
| IdempotencyServiceImplTest | 19 |
| PaymentPersistenceServiceImplTest | 15 |
| **Total** | **55** |

Bank client and request hashing tests were also developed separately.

**Trade-off:**

Mock-based unit tests verify application behaviour but do not prove actual database locking, transaction isolation, or concurrent execution behaviour. Those require dedicated integration and concurrency tests.

---

## 18. Card Data and Security

**Decision:** Do not persist CVV in the gateway's payment records.

**Reason:**

Sensitive authentication data such as CVV must not be retained after authorization.

**Trade-off:**

Avoiding CVV persistence is one security measure, not proof of PCI DSS compliance.

A production implementation would require additional controls for card-data handling, secrets management, access control, transport security, logging, and compliance.

---

## 19. Deliberately Limited Scope

The current implementation focuses on authorization and the engineering problems surrounding reliable payment processing.

The following are outside the current gateway implementation:

- Capture, void, and refund service flows
- Partial captures and refunds
- Multi-currency support
- Merchant onboarding
- Order management
- Real banking provider integrations
- Kafka event publishing
- Separate notification service
- Automated background recovery
- Full production PCI DSS compliance

These may be considered future extensions, but they are not claimed as completed features.

---

## Conclusion

The central engineering challenge in this project is handling the uncertainty that occurs when a gateway communicates with an external banking service.

A bank request can succeed even when the gateway never receives its response. A retry can cause duplicate operations if it is not handled correctly. Concurrent recovery attempts can also corrupt the state of an operation without proper ownership and locking.

The implementation addresses these challenges through idempotency keys, request hashing, processing tokens, pessimistic locking, transaction boundaries, response replay, and recovery based on existing payment persistence.

The focus has been on making the authorization flow reliable before expanding the gateway with additional payment operations and infrastructure.