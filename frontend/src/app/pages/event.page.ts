import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { CurrencyPipe, DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../core/api.service';
import { TicketflowEvent } from '../core/models';
import { SessionService } from '../core/session.service';
import { environment } from '../../environments/environment';

const MAX_PER_BOOKING = 10;

@Component({
  selector: 'app-event',
  imports: [RouterLink, DatePipe, CurrencyPipe, FormsModule],
  template: `
    <a routerLink="/" class="small">← All events</a>

    @if (loadError()) {
      <div class="alert alert--error" role="alert" style="margin-top:1rem">{{ loadError() }}</div>
    } @else if (!event()) {
      <div class="skeleton" style="margin-top:1rem; min-height:260px"></div>
    } @else {
      <div class="two-col" style="margin-top:1rem">
        <article class="card stack">
          <div>
            <p class="accent-date">{{ event()!.startDateTime | date: 'EEEE d MMMM y · HH:mm' }}</p>
            <h1>{{ event()!.title }}</h1>
            <p class="muted">{{ event()!.venue }}, {{ event()!.city }}</p>
          </div>
          @if (event()!.description) {
            <p class="description">{{ event()!.description }}</p>
          }
          @if (event()!.status !== 'PUBLISHED') {
            <div class="alert alert--info">This event is {{ event()!.status }} (visible to administrators only).</div>
          }
        </article>

        <aside class="card stack booking-box">
          <div class="spread">
            <span class="muted">Price per seat</span>
            <strong class="price">{{ event()!.price | currency: currency : 'symbol' : '1.0-2' }}</strong>
          </div>
          <div class="spread small">
            <span class="muted">Seats left</span>
            <span>{{ event()!.availableSeats }} / {{ event()!.capacity }}</span>
          </div>

          @if (event()!.status !== 'PUBLISHED') {
            <p class="muted small">Not on sale.</p>
          } @else if (event()!.availableSeats === 0) {
            <div class="alert alert--warning">Sold out.</div>
          } @else if (!session.authenticated()) {
            <button class="btn btn--primary btn--block" type="button" (click)="session.login()">Sign in to book</button>
          } @else {
            <div class="field">
              <label for="quantity">Seats</label>
              <select id="quantity" class="input" [(ngModel)]="quantity" [disabled]="booking()">
                @for (n of quantities(); track n) { <option [ngValue]="n">{{ n }}</option> }
              </select>
            </div>
            <div class="spread total">
              <span>Total</span>
              <strong>{{ event()!.price * quantity | currency: currency : 'symbol' : '1.0-2' }}</strong>
            </div>
            @if (bookError()) {
              <div class="alert alert--error" role="alert">{{ bookError() }}</div>
            }
            <button class="btn btn--primary btn--block" type="button" [disabled]="booking()" (click)="book()">
              {{ booking() ? 'Reserving your seats…' : 'Book now' }}
            </button>
            <p class="muted small">Your seats are held for 15 minutes while you pay.</p>
          }
        </aside>
      </div>
    }
  `,
  styles: `
    .accent-date { color: var(--accent); font-weight: 600; margin-bottom: 0.25rem; }
    .description { white-space: pre-line; }
    .price { font-size: 1.4rem; }
    .total { padding-top: 0.75rem; border-top: 1px solid var(--border); font-size: 1.05rem; }
    .booking-box { position: sticky; top: 80px; }
  `,
})
export class EventPage {
  /** Route parameter (withComponentInputBinding). */
  readonly id = input.required<string>();

  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  protected readonly session = inject(SessionService);
  protected readonly currency = environment.currency;

  protected readonly event = signal<TicketflowEvent | null>(null);
  protected readonly loadError = signal<string | null>(null);
  protected readonly booking = signal(false);
  protected readonly bookError = signal<string | null>(null);
  protected quantity = 1;

  protected readonly quantities = computed(() => {
    const max = Math.min(MAX_PER_BOOKING, this.event()?.availableSeats ?? 0);
    return Array.from({ length: max }, (_, i) => i + 1);
  });

  constructor() {
    effect(() => {
      const id = Number(this.id());
      this.event.set(null);
      this.loadError.set(null);
      this.api.event(id).subscribe({
        next: (event) => this.event.set(event),
        error: (e) => this.loadError.set(errorMessage(e)),
      });
    });
  }

  protected book(): void {
    const event = this.event();
    if (!event) return;
    this.booking.set(true);
    this.bookError.set(null);
    this.api.book(event.id, this.quantity).subscribe({
      next: (booking) => this.router.navigate(['/bookings', booking.id]),
      error: (e) => {
        this.booking.set(false);
        this.bookError.set(errorMessage(e));
        // Seats may have changed: refresh the counter.
        this.api.event(event.id).subscribe({ next: (fresh) => this.event.set(fresh), error: () => {} });
      },
    });
  }
}
