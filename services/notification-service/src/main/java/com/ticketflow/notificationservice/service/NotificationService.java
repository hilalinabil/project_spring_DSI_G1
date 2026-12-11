package com.ticketflow.notificationservice.service;

import com.ticketflow.messaging.EventEnvelope;
import com.ticketflow.messaging.inbox.Inbox;
import com.ticketflow.notificationservice.channel.NotificationChannel;
import com.ticketflow.notificationservice.dto.NotificationResponse;
import com.ticketflow.notificationservice.dto.PageResponse;
import com.ticketflow.notificationservice.entity.Notification;
import com.ticketflow.notificationservice.entity.NotificationType;
import com.ticketflow.notificationservice.repository.NotificationRepository;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Durable de-duplication: the inbox mark (processed_messages) and the stored
 * notification are committed in ONE transaction. A redelivered message, after
 * a restart or on another instance, is recognized and skipped. Delivery to the
 * channels happens only after the commit.
 */
@Service
@Transactional
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    static final String CONSUMER = "notification-service";

    private final NotificationRepository repository;
    private final Inbox inbox;
    private final List<NotificationChannel> channels;

    public NotificationService(NotificationRepository repository, Inbox inbox, List<NotificationChannel> channels) {
        this.repository = repository;
        this.inbox = inbox;
        this.channels = channels;
    }

    /**
     * @return the stored notification, or empty for a duplicate message
     */
    public Optional<Notification> notify(EventEnvelope<?> source, Long customerId, Long bookingId,
                                         NotificationType type, String message) {
        if (!inbox.firstDelivery(CONSUMER, source.eventId())) {
            log.info("Duplicate {} skipped: messageId={} bookingId={}", source.type(), source.eventId(), bookingId);
            return Optional.empty();
        }
        Notification saved = repository.save(new Notification(customerId, bookingId, type, message, source.eventId()));
        afterCommit(() -> deliver(saved));
        return Optional.of(saved);
    }

    /** Marks the message processed without notifying anyone (e.g. a booking refused during its creation). */
    public void skip(EventEnvelope<?> source, String why) {
        if (inbox.firstDelivery(CONSUMER, source.eventId())) {
            log.debug("{} {} not notified: {}", source.type(), source.eventId(), why);
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> byCustomer(Long customerId, int page, int size) {
        return PageResponse.from(repository.findByCustomerId(customerId,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id")))
                .map(NotificationResponse::from));
    }

    private void deliver(Notification notification) {
        for (NotificationChannel channel : channels) {
            try {
                channel.deliver(notification);
            } catch (RuntimeException e) {
                log.warn("Channel {} could not deliver notification {}: {}", channel.name(), notification.getId(),
                        e.toString());
            }
        }
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
