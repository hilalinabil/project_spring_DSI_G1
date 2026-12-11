/** Shapes of the TicketFlow API (see each service's OpenAPI document). */

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type EventStatus = 'DRAFT' | 'PUBLISHED' | 'CLOSED';

export interface TicketflowEvent {
  id: number;
  title: string;
  description: string | null;
  venue: string;
  city: string;
  /** Local date-time of the venue, e.g. 2030-01-01T20:00:00 */
  startDateTime: string;
  price: number;
  capacity: number;
  availableSeats: number;
  status: EventStatus;
  createdAt: string;
}

export interface EventRequest {
  title: string;
  description: string | null;
  venue: string;
  city: string;
  startDateTime: string;
  price: number;
  capacity: number;
}

export type BookingStatus = 'RESERVING' | 'PENDING_PAYMENT' | 'CONFIRMED' | 'CANCELLED';
export type CancellationReason = 'CUSTOMER' | 'PAYMENT_TIMEOUT' | 'RESERVATION_REFUSED' | 'RESERVATION_FAILED';

export interface Booking {
  id: number;
  customerId: number;
  eventId: number;
  quantity: number;
  unitPrice: number;
  totalPrice: number;
  status: BookingStatus;
  cancellationReason: CancellationReason | null;
  createdAt: string;
  /** Payment deadline (PENDING_PAYMENT only). */
  expiresAt: string | null;
}

export type PaymentStatus = 'PENDING' | 'SUCCEEDED' | 'CANCELLED' | 'REFUNDED';

export interface Payment {
  id: number;
  bookingId: number;
  customerId: number;
  amount: number;
  status: PaymentStatus;
  cardLast4: string | null;
  failedAttempts: number;
  lastFailureReason: string | null;
  createdAt: string;
  expiresAt: string | null;
  paidAt: string | null;
}

export interface PayRequest {
  cardHolder: string;
  cardNumber: string;
  expiry: string;
  cvc: string;
}

export type TicketStatus = 'VALID' | 'USED' | 'VOID';

export interface Ticket {
  id: number;
  code: string;
  bookingId: number;
  eventId: number;
  customerId: number;
  seatIndex: number;
  status: TicketStatus;
  issuedAt: string;
  usedAt: string | null;
}

export type NotificationType =
  | 'BOOKING_CREATED'
  | 'BOOKING_CONFIRMED'
  | 'BOOKING_CANCELLED'
  | 'PAYMENT_FAILED'
  | 'PAYMENT_REFUNDED';

export interface AppNotification {
  id: number;
  customerId: number;
  bookingId: number | null;
  type: NotificationType;
  message: string;
  createdAt: string;
}

export interface Customer {
  id: number;
  firstName: string;
  lastName: string;
  email: string;
  phone: string | null;
  createdAt: string;
}

export interface CustomerRequest {
  firstName: string;
  lastName: string;
  email: string;
  phone: string | null;
}

/** Error body of every service (status, error, message, path, timestamp). */
export interface ApiError {
  status: number;
  error: string;
  message: string;
  path?: string;
}
