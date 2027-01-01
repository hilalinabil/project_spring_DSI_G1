package com.ticketflow.ticketservice.service;

import com.ticketflow.ticketservice.dto.PageResponse;
import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.entity.BookingRecord;
import com.ticketflow.ticketservice.entity.Ticket;
import com.ticketflow.ticketservice.exception.TicketNotFoundException;
import com.ticketflow.ticketservice.repository.BookingRecordRepository;
import com.ticketflow.ticketservice.repository.TicketRepository;
import java.security.SecureRandom;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TicketService {

    private static final Logger log = LoggerFactory.getLogger(TicketService.class);

    /** No 0/O/1/I: codes are read aloud and typed at the door. 32^12 = 2^60 codes. */
    private static final char[] ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final int CODE_LENGTH = 12;

    private final TicketRepository repository;
    private final BookingRecordRepository bookings;
    private final SecureRandom random = new SecureRandom();

    public TicketService(TicketRepository repository, BookingRecordRepository bookings) {
        this.repository = repository;
        this.bookings = bookings;
    }

    /**
     * BookingConfirmed: one ticket per seat. Idempotent (issued once per booking),
     * and nothing is issued for a booking already cancelled.
     *
     * @return number of tickets issued by this call
     */
    public int issueForBooking(Long bookingId, Long eventId, Long customerId, int quantity) {
        BookingRecord booking = lock(bookingId);
        if (booking.isCancelled()) {
            log.info("Booking {} was cancelled before its confirmation arrived: no ticket", bookingId);
            return 0;
        }
        if (booking.isTicketsIssued()) {
            log.info("Tickets of booking {} already issued: BookingConfirmed ignored", bookingId);
            return 0;
        }
        for (int seat = 1; seat <= quantity; seat++) {
            repository.save(new Ticket(newCode(), bookingId, eventId, customerId, seat));
        }
        booking.markIssued();
        log.info("{} ticket(s) issued for booking {} (event {})", quantity, bookingId, eventId);
        return quantity;
    }

    /** BookingCancelled: every still-valid ticket of the booking becomes VOID; later confirmations issue nothing. */
    public int voidBooking(Long bookingId) {
        lock(bookingId).markCancelled();
        int voided = 0;
        for (Ticket ticket : repository.findByBookingIdOrderBySeatIndex(bookingId)) {
            if (ticket.voidIt()) {
                voided++;
            }
        }
        if (voided > 0) {
            log.info("{} ticket(s) of booking {} voided", voided, bookingId);
        }
        return voided;
    }

    /**
     * Locks the booking's row, creating it if needed. Two threads creating it at
     * the same time: one INSERT fails on the primary key, its transaction rolls
     * back and the Kafka error handler retries it; the retry finds the row.
     */
    private BookingRecord lock(Long bookingId) {
        return bookings.findForUpdate(bookingId)
                .orElseGet(() -> bookings.saveAndFlush(new BookingRecord(bookingId)));
    }

    public TicketResponse checkIn(String code) {
        Ticket ticket = find(code);
        ticket.checkIn();
        log.info("Ticket {} checked in (booking {}, event {})", code, ticket.getBookingId(), ticket.getEventId());
        return TicketResponse.from(ticket);
    }

    @Transactional(readOnly = true)
    public TicketResponse get(String code) {
        return TicketResponse.from(find(code));
    }

    @Transactional(readOnly = true)
    public List<TicketResponse> byBooking(Long bookingId) {
        return repository.findByBookingIdOrderBySeatIndex(bookingId).stream().map(TicketResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<TicketResponse> byCustomer(Long customerId, int page, int size) {
        return PageResponse.from(repository.findByCustomerId(customerId,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "issuedAt", "id"))).map(TicketResponse::from));
    }

    private Ticket find(String code) {
        return repository.findByCode(code.toUpperCase()).orElseThrow(() -> new TicketNotFoundException(code));
    }

    private String newCode() {
        char[] code = new char[CODE_LENGTH];
        for (int i = 0; i < CODE_LENGTH; i++) {
            code[i] = ALPHABET[random.nextInt(ALPHABET.length)];
        }
        return new String(code);
    }
}
