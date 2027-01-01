package com.ticketflow.bookingservice.repository;

import com.ticketflow.bookingservice.entity.Booking;
import com.ticketflow.bookingservice.entity.BookingStatus;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Page<Booking> findByCustomerId(Long customerId, Pageable pageable);

    /** Unpaid bookings past their payment deadline (oldest first, bounded). */
    @Query("select b.id from Booking b where b.status = :status and b.expiresAt < :now order by b.expiresAt")
    List<Long> findIdsExpiredAt(@Param("status") BookingStatus status, @Param("now") Instant now, Pageable limit);

    /** Bookings stuck in a status since before {@code before} (oldest first, bounded). */
    @Query("select b.id from Booking b where b.status = :status and b.createdAt < :before order by b.createdAt")
    List<Long> findIdsStuckSince(@Param("status") BookingStatus status, @Param("before") Instant before,
                                 Pageable limit);
}
