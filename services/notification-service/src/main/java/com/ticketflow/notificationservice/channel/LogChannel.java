package com.ticketflow.notificationservice.channel;

import com.ticketflow.notificationservice.entity.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Always on: the notification as a log line (ids and amounts only, no personal data). */
@Component
public class LogChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(LogChannel.class);

    @Override
    public String name() {
        return "log";
    }

    @Override
    public void deliver(Notification n) {
        log.info("Notification sent: [{}] customer {} booking {}: {} (messageId={})", n.getType(), n.getCustomerId(),
                n.getBookingId(), n.getMessage(), n.getSourceMessageId());
    }
}
