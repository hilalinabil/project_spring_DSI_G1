package com.ticketflow.paymentservice.repository;

import com.ticketflow.paymentservice.entity.Payment;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByBookingId(Long bookingId);

    boolean existsByBookingId(Long bookingId);

    Page<Payment> findByCustomerId(Long customerId, Pageable pageable);
}
