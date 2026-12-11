package com.ticketflow.notificationservice.dto;

import com.ticketflow.notificationservice.entity.Notification;
import com.ticketflow.notificationservice.entity.NotificationType;
import java.time.Instant;

public record NotificationResponse(Long id, Long customerId, Long bookingId, NotificationType type, String message,
                                   Instant createdAt) {

    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getId(), n.getCustomerId(), n.getBookingId(), n.getType(), n.getMessage(),
                n.getCreatedAt());
    }
}
