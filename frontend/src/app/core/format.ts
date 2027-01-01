import { BookingStatus, CancellationReason, NotificationType, PaymentStatus, TicketStatus } from './models';

/** Human labels and badge tones for the API's enums. */

export type Tone = 'neutral' | 'info' | 'success' | 'warning' | 'danger';

export const BOOKING_STATUS: Record<BookingStatus, { label: string; tone: Tone }> = {
  RESERVING: { label: 'Reserving seats', tone: 'info' },
  PENDING_PAYMENT: { label: 'Awaiting payment', tone: 'warning' },
  CONFIRMED: { label: 'Confirmed', tone: 'success' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
};

export const CANCELLATION_REASON: Record<CancellationReason, string> = {
  CUSTOMER: 'Cancelled by you',
  PAYMENT_TIMEOUT: 'Not paid in time',
  RESERVATION_REFUSED: 'Seats no longer available',
  RESERVATION_FAILED: 'Reservation failed',
};

export const PAYMENT_STATUS: Record<PaymentStatus, { label: string; tone: Tone }> = {
  PENDING: { label: 'To pay', tone: 'warning' },
  SUCCEEDED: { label: 'Paid', tone: 'success' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
  REFUNDED: { label: 'Refunded', tone: 'info' },
};

export const TICKET_STATUS: Record<TicketStatus, { label: string; tone: Tone }> = {
  VALID: { label: 'Valid', tone: 'success' },
  USED: { label: 'Used', tone: 'neutral' },
  VOID: { label: 'Void', tone: 'danger' },
};

export const NOTIFICATION_ICON: Record<NotificationType, string> = {
  BOOKING_CREATED: '🕒',
  BOOKING_CONFIRMED: '✅',
  BOOKING_CANCELLED: '✖',
  PAYMENT_FAILED: '⚠',
  PAYMENT_REFUNDED: '↩',
};

/** 4242424242424242 -> "4242 4242 4242 4242" (input formatting only). */
export function groupCardNumber(value: string): string {
  return value
    .replace(/\D/g, '')
    .slice(0, 19)
    .replace(/(\d{4})(?=\d)/g, '$1 ');
}
