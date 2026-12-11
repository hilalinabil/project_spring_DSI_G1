package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.config.BookingProperties;
import com.ticketflow.bookingservice.entity.BookingStatus;
import com.ticketflow.bookingservice.entity.CancellationReason;
import com.ticketflow.bookingservice.repository.BookingRepository;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cancels, one transaction per booking:
 * <ul>
 *   <li>PENDING_PAYMENT bookings past their payment deadline (PAYMENT_TIMEOUT);</li>
 *   <li>bookings stuck in RESERVING (crash or database outage during creation,
 *       RESERVATION_FAILED).</li>
 * </ul>
 * Each cancellation publishes BookingCancelled: event-service releases the
 * seats. Safe with several instances: a booking changed concurrently (paid at
 * the last second, or cancelled by another instance) fails its optimistic lock
 * and is skipped.
 */
@Component
public class BookingExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryJob.class);
    private static final int BATCH = 100;

    private final BookingRepository repository;
    private final BookingTransitions transitions;
    private final BookingProperties properties;

    public BookingExpiryJob(BookingRepository repository, BookingTransitions transitions,
                            BookingProperties properties) {
        this.repository = repository;
        this.transitions = transitions;
        this.properties = properties;
    }

    @Scheduled(initialDelayString = "${ticketflow.booking.expiry-initial-delay:30s}",
            fixedDelayString = "${ticketflow.booking.expiry-interval:30s}")
    public void run() {
        try {
            int expired = cancelAll(repository.findIdsExpiredAt(BookingStatus.PENDING_PAYMENT,
                    Instant.now().minus(properties.expiryGrace()),
                    PageRequest.ofSize(BATCH)), CancellationReason.PAYMENT_TIMEOUT);
            int stuck = cancelAll(repository.findIdsStuckSince(BookingStatus.RESERVING,
                    Instant.now().minus(properties.reservingTimeout()), PageRequest.ofSize(BATCH)),
                    CancellationReason.RESERVATION_FAILED);
            if (expired + stuck > 0) {
                log.info("Expiry job: {} unpaid booking(s) expired, {} stuck booking(s) cancelled", expired, stuck);
            }
        } catch (RuntimeException e) {
            log.warn("Expiry job run failed, retried next run: {}", e.toString());
        }
    }

    private int cancelAll(List<Long> ids, CancellationReason reason) {
        int done = 0;
        for (Long id : ids) {
            try {
                transitions.cancel(id, reason);
                done++;
            } catch (RuntimeException e) {
                log.info("Booking {} not cancelled by the expiry job ({}): changed concurrently", id,
                        e.getClass().getSimpleName());
            }
        }
        return done;
    }
}
