import { Component, inject, signal } from '@angular/core';
import { AsyncPipe, CurrencyPipe, DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../core/api.service';
import { EventLookupService } from '../core/event-lookup.service';
import { BOOKING_STATUS, CANCELLATION_REASON } from '../core/format';
import { Booking, Page } from '../core/models';
import { environment } from '../../environments/environment';

@Component({
  selector: 'app-bookings',
  imports: [RouterLink, DatePipe, CurrencyPipe, AsyncPipe],
  template: `
    <div class="page-head">
      <h1>My bookings</h1>
      <p>Pay pending bookings before their deadline, or cancel the ones you no longer need.</p>
    </div>

    @if (error()) {
      <div class="alert alert--error" role="alert">{{ error() }}</div>
    } @else if (!bookings()) {
      <div class="skeleton"></div>
    } @else if (bookings()!.content.length === 0) {
      <div class="empty card">
        <div class="empty__icon">🎫</div>
        <p>You have no bookings yet.</p>
        <a routerLink="/" class="btn btn--primary">Browse events</a>
      </div>
    } @else {
      <div class="stack">
        @for (b of bookings()!.content; track b.id) {
          <a class="card card--link booking-row" [routerLink]="['/bookings', b.id]">
            <div class="booking-row__main">
              @let event = events.get(b.eventId) | async;
              <h3>{{ event?.title ?? 'Event #' + b.eventId }}</h3>
              <p class="muted small">
                Booking #{{ b.id }} · {{ b.quantity }} seat{{ b.quantity > 1 ? 's' : '' }} · booked {{ b.createdAt | date: 'd MMM y, HH:mm' }}
                @if (event) { · {{ event.startDateTime | date: 'd MMM y' }} }
              </p>
              @if (b.status === 'CANCELLED' && b.cancellationReason) {
                <p class="muted small">{{ reasons[b.cancellationReason] }}</p>
              }
              @if (b.status === 'PENDING_PAYMENT' && b.expiresAt) {
                <p class="small warn">Pay before {{ b.expiresAt | date: 'HH:mm' }}</p>
              }
            </div>
            <div class="booking-row__side">
              <span class="badge badge--{{ statuses[b.status].tone }}">{{ statuses[b.status].label }}</span>
              <strong>{{ b.totalPrice | currency: currency : 'symbol' : '1.0-2' }}</strong>
            </div>
          </a>
        }
      </div>
      @if (bookings()!.totalPages > 1) {
        <nav class="pager" aria-label="Pages">
          <button class="btn btn--ghost btn--sm" type="button" [disabled]="page() === 0" (click)="load(page() - 1)">Previous</button>
          <span class="muted small">Page {{ page() + 1 }} of {{ bookings()!.totalPages }}</span>
          <button class="btn btn--ghost btn--sm" type="button" [disabled]="page() + 1 >= bookings()!.totalPages" (click)="load(page() + 1)">Next</button>
        </nav>
      }
    }
  `,
  styles: `
    .booking-row { display: flex; justify-content: space-between; gap: 1rem; align-items: center; }
    .booking-row h3, .booking-row p { margin: 0; }
    .booking-row__main { min-width: 0; display: flex; flex-direction: column; gap: 0.2rem; }
    .booking-row__side { display: flex; flex-direction: column; align-items: flex-end; gap: 0.4rem; }
    .warn { color: var(--warning); font-weight: 600; }
  `,
})
export class BookingsPage {
  private readonly api = inject(ApiService);
  protected readonly events = inject(EventLookupService);
  protected readonly currency = environment.currency;
  protected readonly statuses = BOOKING_STATUS;
  protected readonly reasons = CANCELLATION_REASON;
  protected readonly bookings = signal<Page<Booking> | null>(null);
  protected readonly page = signal(0);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.load(0);
  }

  protected load(page: number): void {
    this.page.set(page);
    this.bookings.set(null);
    this.api.myBookings(page).subscribe({
      next: (result) => this.bookings.set(result),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }
}
