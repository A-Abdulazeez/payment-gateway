package az.dev.paymentgateway.payment.repository;

import az.dev.paymentgateway.payment.entity.IdempotencyRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByIdempotencyKey(String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM IdempotencyRecord i WHERE i.idempotencyKey = :key")
    Optional<IdempotencyRecord> findByIdempotencyKeyLock(@Param("Key") String idempotencyKey);
}
