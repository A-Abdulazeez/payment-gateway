# Technical Trade-offs and Design Decisions

## 1. Overview

This document records the important engineering decisions made during the development of the payment gateway, the reasoning behind them, and the trade-offs introduced by each decision.

The current implementation supports payment authorization, capture, void, and refund. It focuses on reliable payment processing, idempotency, safe retry handling, failure recovery, and consistent local persistence.

The goal is to understand and implement the problems that arise when a payment gateway communicates with an external banking service, especially when requests fail, responses are lost, or multiple requests attempt to process the same payment concurrently.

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

**Decision:** Use a unique idempotency key for each payment operation: authorization, capture, void, and refund.

**Problem:**

A client may retry a request because of a timeout, network interruption, or lost response. Without idempotency, the gateway could send the same operation to the bank more than once.

**Implementation:**

An `IdempotencyRecord` stores:
- Idempotency key
- Request hash
- Operation type
- Processing status
- Processing token
- Processing start time
- Serialized response
- Optional associated Payment

The database enforces uniqueness on the idempotency key.

The relationship between `IdempotencyRecord` and `Payment` is many-to-one and nullable. This allows an authorization record to exist before a Payment is created, while separate capture, void, and refund records can reference the same Payment.

**Behaviour:**

- Same key and same request: reuse the existing operation.
- Same key and different request: reject the request.
- COMPLETED: return the stored response.
- PROCESSING: attempt recovery when eligible.
- FAILED: restart processing with a new processing token.

**Trade-off:**

This introduces additional database records and application logic. However, it prevents duplicate operations caused by repeated client requests and provides a consistent way to handle retries across the payment lifecycle.

---

## 4. Request Hashing

**Decision:** Use SHA-256 to generate a hash from the relevant request data and payment identifier.

**Implementation:**

The fields used depend on the operation:

- **Authorization:** Card number, expiry month, expiry year, amount, order ID, and customer ID.
- **Capture:** Payment ID and capture amount.
- **Void:** Payment ID.
- **Refund:** Payment ID.

Operations without a request body use the payment ID to generate their request hash.

**Reason:**

An idempotency key should not be reusable with a different operation or payload. The request hash allows the gateway to detect changes between repeated requests using the same key.

**Trade-off:**

SHA-256 is an unkeyed hash. For production, HMAC-SHA256 with a securely managed secret could provide additional protection against offline guessing of predictable request data.

The hash is used for request comparison, not encryption.

## 5. Processing Tokens

**Decision:** Assign a UUID processing token to each processing attempt.

**Problem:**

A request that originally started processing may continue running after another request has claimed recovery.

Without ownership validation, the older request could overwrite the result produced by the newer attempt.

**Implementation:**

- A new idempotency record receives a UUID processing token.
- A recovery attempt receives a new token.
- Persistence operations verify that the supplied token still matches the record.
- Failure updates also verify processing ownership.
- Failed records receive a new token when processing is restarted.

These checks are applied across authorization, capture, void, and refund operations.

**Trade-off:**

This adds ownership checks to the persistence and failure-handling logic, but prevents stale processing attempts from modifying records after losing ownership.

---

## 6. Pessimistic Locking

**Decision:** Use pessimistic write locking when accessing idempotency records and Payment records during critical operations.

**Implementation:**

The repositories use dedicated locking queries:

- `findByIdempotencyKeyLock`
- `findByIdWithLock`

These queries use `PESSIMISTIC_WRITE`.

**Reason:**

Concurrent requests must not independently claim the same idempotency record or perform conflicting state transitions on the same Payment.

The database locks serialize competing operations while the application validates and updates the relevant records.

**Alternative:**

Optimistic locking with a version field could detect conflicting updates when transactions commit.

**Trade-off:**

Pessimistic locking provides direct protection during critical updates but can reduce concurrency when multiple requests contend for the same records. Transactions must therefore remain short.

---

## 7. Recovery Timeout

**Decision:** Allow recovery of a PROCESSING record only after one minute.

**Reason:**

A bank request may still be executing because of network latency or temporary service issues. Recovering too early could interfere with an operation that has not finished.

**Implementation:**

The `isProcessingExpired()` method compares the processing timestamp with the current time and checks whether at least one minute has elapsed.

When an expired record is recovered:
- The existing processing attempt is considered eligible for recovery.
- A new processing token is assigned.
- The processing start time is reset.
- The recovery path checks whether a Payment is already associated with the record.

**Trade-off:**

One minute is a fixed implementation choice. A production system should make the threshold configurable and align it with external request timeouts and expected bank processing duration.

A timeout does not guarantee that the original bank request has stopped executing. Processing-token ownership checks and bank-side idempotency remain necessary to protect against overlapping attempts.

---

## 8. External Bank Calls Outside Database Transactions

**Decision:** Keep external bank HTTP requests outside local database transactions.

**Reason:**

External HTTP calls can be slow or fail unexpectedly. Holding database transactions open while waiting for a bank response can cause unnecessary lock contention and long-running transactions.

**Implementation:**

The gateway performs the bank authorization, capture, void, or refund request separately from the transactional persistence operation.

After a successful bank response, local persistence is handled in a database transaction. This transaction updates the Payment, creates its PaymentHistory entry, and completes the associated idempotency record.

**Trade-off:**

The gateway and bank do not share a distributed transaction. The bank could successfully process an operation while the gateway fails to persist the result.

The idempotency and recovery mechanisms address this problem.

---

## 9. Handling Ambiguous Bank Failures

**Decision:** Treat network failures and server-side errors as potentially ambiguous outcomes.

**Problem:**

A timeout does not necessarily mean the bank rejected or failed to process the request. The bank may have completed the operation, but the gateway may not have received the response.

**Implementation:**

- `HttpServerErrorException` and `ResourceAccessException` leave the idempotency record in PROCESSING.
- The gateway does not immediately mark these requests FAILED.
- Recovery retries the bank request using the same idempotency key.
- Client-side HTTP errors are handled separately and mark the idempotency record FAILED.

**Reason:**

Retrying an operation with a different key could cause the bank to execute it more than once.

**Trade-off:**

Some requests can remain PROCESSING until recovery is attempted. This requires an appropriate recovery process and operational monitoring in a production environment.

---

## 10. Bank-Side Idempotency

**Decision:** Forward the gateway's idempotency key to the bank through the `Idempotency-Key` HTTP header.

**Reason:**

Gateway-side idempotency alone is insufficient when the external bank may have already processed an operation before a timeout occurs.

The bank must also recognize repeated requests.

**Implementation:**

The `BankClient` uses Spring's `RestClient` to communicate with the mock bank and forwards the same idempotency key for authorization, capture, void, and refund requests.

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

The gateway uses the existing Payment to recover the operation's response instead of calling the bank again.

**Payment does not exist:**

For authorization, the gateway retries the bank request using the same idempotency key.

For capture, void, and refund, the gateway uses the existing Payment to obtain the information required to retry the corresponding bank operation.

**Reason:**

Authorization creates the Payment, while subsequent operations act on an existing Payment. Recovery must account for this difference to avoid unnecessary bank requests and duplicate operations.

**Trade-off:**

The recovery process requires additional database checks and coordination between the idempotency service, payment service, and persistence service.

---

## 12. Atomic Local Persistence

**Decision:** Persist each successful payment operation, its history entry, and its completed idempotency response inside one database transaction.

**Implementation:**

The `PaymentPersistenceServiceImpl` handles the local persistence of the four payment operations.

The persistence process includes:

1. Lock the relevant Payment record when one already exists.
2. Lock the associated idempotency record.
3. Verify the processing token.
4. Create or update the Payment.
5. Create the corresponding PaymentHistory entry.
6. Map the updated Payment and bank response to the operation's response DTO.
7. Serialize the response.
8. Mark the idempotency record COMPLETED.
9. Save the completed idempotency record.

Authorization creates a new Payment, while capture, void, and refund update an existing Payment.

**Reason:**

These changes represent one logical operation and should not be partially committed.

**Trade-off:**

Local database changes are atomic, but a successful external bank operation cannot be rolled back by the local database transaction. That remains the responsibility of the idempotency and recovery design.

---

## 13. Serialized Response Storage

**Decision:** Store the serialized operation response in the idempotency record.

**Reason:**

When a completed request is repeated, the gateway should return the original result rather than contact the bank again.

**Implementation:**

The response is serialized when an operation completes and deserialized when a completed request is replayed.

This applies to authorization, capture, void, and refund responses.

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

The gateway records the following transitions:

- `null → AUTHORIZED`
- `AUTHORIZED → CAPTURED`
- `AUTHORIZED → VOIDED`
- `CAPTURED → REFUNDED`

**Trade-off:**

Maintaining payment history introduces additional database writes. Payment state changes and their corresponding history records must remain consistent.

---

## 15. Failure Classification

**Decision:** Handle client-side HTTP errors differently from server-side and network failures.

**Current implementation:**

- `HttpClientErrorException`: mark the idempotency record FAILED and rethrow the exception.
- `HttpServerErrorException`: leave the record PROCESSING.
- `ResourceAccessException`: leave the record PROCESSING.

This classification applies to the bank operations handled by the gateway.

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

**Implementation:**

The gateway communicates with the mock bank through the `BankClient`, which uses Spring's `RestClient`.

The gateway implements the corresponding authorization, capture, void, and refund flows.

**Trade-off:**

The mock bank cannot fully represent the behaviour, security requirements, availability guarantees, or integration constraints of a real banking provider.

A real provider integration would require adapting the client to the provider's API, authentication mechanism, error responses, and operational guarantees.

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
- Authorization, capture, void, and refund flows
- Payment state validation
- Payment persistence
- Payment history persistence
- Bank client requests and responses
- Error handling
- Concurrent idempotency requests

**Latest verification result:**

The latest `./mvnw clean verify` run reported:
- 156 tests executed
- 0 test failures
- 1 test error
- The error occurred in `PaymentGatewayApplicationTests.contextLoads` because the application could not connect to PostgreSQL on port `5433`.

The application-context test therefore still needs to pass before the full verification can be considered successful.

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

The current implementation focuses on the core payment lifecycle and the engineering problems surrounding reliable payment processing.

The following are outside the current gateway implementation:

- Partial captures and refunds
- Multi-currency support