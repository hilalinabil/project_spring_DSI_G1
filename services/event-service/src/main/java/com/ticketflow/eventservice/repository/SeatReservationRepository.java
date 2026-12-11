package com.ticketflow.eventservice.repository;

import com.ticketflow.eventservice.entity.SeatReservation;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeatReservationRepository extends JpaRepository<SeatReservation, Long> {

    /** SELECT ... FOR UPDATE: a release and a retried reservation of the same booking are serialized. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from SeatReservation r where r.bookingId = :bookingId")
    Optional<SeatReservation> findForUpdate(@Param("bookingId") Long bookingId);
}
