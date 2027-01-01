package com.ticketflow.notificationservice.channel;

import com.ticketflow.notificationservice.entity.Notification;

/**
 * A way to deliver a stored notification (log, Telegram, ...). Called AFTER the
 * notification is committed; a channel failure is logged and never undoes it
 * (the notification stays visible in the API).
 */
public interface NotificationChannel {

    String name();

    void deliver(Notification notification);
}
