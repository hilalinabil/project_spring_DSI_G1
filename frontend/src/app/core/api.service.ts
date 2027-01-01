import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  ApiError,
  AppNotification,
  Booking,
  Customer,
  CustomerRequest,
  EventRequest,
  EventStatus,
  Page,
  PayRequest,
  Payment,
  Ticket,
  TicketflowEvent,
} from './models';

/**
 * Typed client of the TicketFlow API, through the gateway. The access token is
 * added by the OIDC interceptor (secureRoutes in app.config.ts); the services
 * know who is calling from it, so "my" endpoints take no customer id.
 */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/api`;

  // ---- events (catalogue: public) ----
  events(page = 0, size = 12, status?: EventStatus): Observable<Page<TicketflowEvent>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (status && status !== 'PUBLISHED') {
      params = params.set('status', status);
    }
    return this.http.get<Page<TicketflowEvent>>(`${this.base}/events`, { params });
  }

  event(id: number): Observable<TicketflowEvent> {
    return this.http.get<TicketflowEvent>(`${this.base}/events/${id}`);
  }

  createEvent(request: EventRequest): Observable<TicketflowEvent> {
    return this.http.post<TicketflowEvent>(`${this.base}/events`, request);
  }

  publishEvent(id: number): Observable<TicketflowEvent> {
    return this.http.patch<TicketflowEvent>(`${this.base}/events/${id}/publish`, null);
  }

  closeEvent(id: number): Observable<TicketflowEvent> {
    return this.http.patch<TicketflowEvent>(`${this.base}/events/${id}/close`, null);
  }

  // ---- bookings ----
  book(eventId: number, quantity: number): Observable<Booking> {
    return this.http.post<Booking>(`${this.base}/bookings`, { eventId, quantity });
  }

  myBookings(page = 0, size = 20): Observable<Page<Booking>> {
    return this.http.get<Page<Booking>>(`${this.base}/bookings`, { params: { page, size } });
  }

  booking(id: number): Observable<Booking> {
    return this.http.get<Booking>(`${this.base}/bookings/${id}`);
  }

  cancelBooking(id: number): Observable<Booking> {
    return this.http.post<Booking>(`${this.base}/bookings/${id}/cancel`, null);
  }

  // ---- payments ----
  payment(bookingId: number): Observable<Payment> {
    return this.http.get<Payment>(`${this.base}/payments/bookings/${bookingId}`);
  }

  pay(bookingId: number, request: PayRequest): Observable<Payment> {
    return this.http.post<Payment>(`${this.base}/payments/bookings/${bookingId}/pay`, request);
  }

  // ---- tickets ----
  ticketsOfBooking(bookingId: number): Observable<Ticket[]> {
    return this.http.get<Ticket[]>(`${this.base}/tickets`, { params: { bookingId } });
  }

  myTickets(page = 0, size = 50): Observable<Page<Ticket>> {
    return this.http.get<Page<Ticket>>(`${this.base}/tickets`, { params: { page, size } });
  }

  ticket(code: string): Observable<Ticket> {
    return this.http.get<Ticket>(`${this.base}/tickets/${encodeURIComponent(code)}`);
  }

  checkIn(code: string): Observable<Ticket> {
    return this.http.post<Ticket>(`${this.base}/tickets/${encodeURIComponent(code)}/check-in`, null);
  }

  // ---- notifications ----
  myNotifications(page = 0, size = 20): Observable<Page<AppNotification>> {
    return this.http.get<Page<AppNotification>>(`${this.base}/notifications`, { params: { page, size } });
  }

  // ---- profile ----
  me(): Observable<Customer> {
    return this.http.get<Customer>(`${this.base}/customers/me`);
  }

  updateMe(request: CustomerRequest): Observable<Customer> {
    return this.http.put<Customer>(`${this.base}/customers/me`, request);
  }
}

/** A readable message for any failed API call. */
export function errorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    const body = error.error as Partial<ApiError> | null;
    if (body && typeof body === 'object' && body.message) {
      return body.message;
    }
    switch (error.status) {
      case 0:
        return 'The server cannot be reached. Check your connection and try again.';
      case 401:
        return 'Your session has expired. Please sign in again.';
      case 403:
        return 'You are not allowed to do this.';
      case 404:
        return 'Not found.';
      case 503:
        return 'The service is temporarily unavailable. Try again in a moment.';
      default:
        return `Unexpected error (${error.status}).`;
    }
  }
  return 'Unexpected error.';
}
