package com.ticketflow.ticketservice.repository;

import com.ticketflow.ticketservice.entity.BookingRecord;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRecordRepository extends JpaRepository<BookingRecord, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from BookingRecord b where b.bookingId = :bookingId")
    Optional<BookingRecord> findForUpdate(@Param("bookingId") Long bookingId);
}
