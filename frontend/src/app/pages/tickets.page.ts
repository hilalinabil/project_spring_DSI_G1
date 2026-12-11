import { Component, inject, signal } from '@angular/core';
import { AsyncPipe, DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../core/api.service';
import { EventLookupService } from '../core/event-lookup.service';
import { TICKET_STATUS } from '../core/format';
import { Page, Ticket } from '../core/models';

@Component({
  selector: 'app-tickets',
  imports: [RouterLink, DatePipe, AsyncPipe],
  template: `
    <div class="page-head">
      <h1>My tickets</h1>
      <p>One ticket per seat. Show its code at the entrance.</p>
    </div>
    @if (error()) {
      <div class="alert alert--error" role="alert">{{ error() }}</div>
    } @else if (!tickets()) {
      <div class="skeleton"></div>
    } @else if (tickets()!.content.length === 0) {
      <div class="empty card">
        <div class="empty__icon">🎟</div>
        <p>No tickets yet. Tickets are issued as soon as a booking is paid.</p>
        <a routerLink="/bookings" class="btn btn--ghost">My bookings</a>
      </div>
    } @else {
      <div class="grid">
        @for (t of tickets()!.content; track t.id) {
          @let event = events.get(t.eventId) | async;
          <article class="card ticket" [class.ticket--off]="t.status !== 'VALID'">
            <div class="spread">
              <span class="muted small">Booking #{{ t.bookingId }} · seat {{ t.seatIndex }}</span>
              <span class="badge badge--{{ statuses[t.status].tone }}">{{ statuses[t.status].label }}</span>
            </div>
            <h3>{{ event?.title ?? 'Event #' + t.eventId }}</h3>
            @if (event) {
              <p class="muted small">{{ event.startDateTime | date: 'EEE d MMM y · HH:mm' }} · {{ event.venue }}</p>
            }
            <div class="mono code">{{ t.code }}</div>
            @if (t.usedAt) { <p class="muted small">Checked in {{ t.usedAt | date: 'd MMM, HH:mm' }}</p> }
          </article>
        }
      </div>
    }
  `,
  styles: `
    .ticket { display: flex; flex-direction: column; gap: 0.4rem; border-left: 4px solid var(--accent); }
    .ticket h3, .ticket p { margin: 0; }
    .ticket--off { opacity: 0.6; border-left-color: var(--border); }
    .code { font-size: 1.2rem; font-weight: 700; padding: 0.5rem; text-align: center; background: var(--surface-muted); border-radius: var(--radius-sm); }
  `,
})
export class TicketsPage {
  private readonly api = inject(ApiService);
  protected readonly events = inject(EventLookupService);
  protected readonly statuses = TICKET_STATUS;
  protected readonly tickets = signal<Page<Ticket> | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.myTickets().subscribe({
      next: (t) => this.tickets.set(t),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }
}
