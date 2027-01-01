package com.ticketflow.ticketservice.repository;

import com.ticketflow.ticketservice.entity.Ticket;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    Optional<Ticket> findByCode(String code);

    List<Ticket> findByBookingIdOrderBySeatIndex(Long bookingId);

    boolean existsByBookingId(Long bookingId);

    Page<Ticket> findByCustomerId(Long customerId, Pageable pageable);
}
