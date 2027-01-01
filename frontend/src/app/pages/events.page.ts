import { Component, inject, signal } from '@angular/core';
import { CurrencyPipe, DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../core/api.service';
import { Page, TicketflowEvent } from '../core/models';
import { environment } from '../../environments/environment';

@Component({
  selector: 'app-events',
  imports: [RouterLink, DatePipe, CurrencyPipe],
  template: `
    <section class="hero">
      <h1>Find your next event</h1>
      <p>Concerts, shows and conferences. Book your seats in a few clicks, pay securely, get your tickets instantly.</p>
    </section>

    @if (error()) {
      <div class="alert alert--error" role="alert">{{ error() }}
        <button class="btn btn--ghost btn--sm" type="button" (click)="load(page())">Retry</button>
      </div>
    } @else if (!events()) {
      <div class="grid">
        @for (i of [1, 2, 3, 4, 5, 6]; track i) { <div class="skeleton"></div> }
      </div>
    } @else if (events()!.content.length === 0) {
      <div class="empty card"><div class="empty__icon">🎭</div>No events on sale right now. Come back soon!</div>
    } @else {
      <div class="grid">
        @for (event of events()!.content; track event.id) {
          <a class="card card--link event-card" [routerLink]="['/events', event.id]">
            <div class="event-card__date">
              <span class="event-card__day">{{ event.startDateTime | date: 'd' }}</span>
              <span class="event-card__month">{{ event.startDateTime | date: 'MMM y' }}</span>
            </div>
            <h3>{{ event.title }}</h3>
            <p class="muted small">{{ event.venue }} · {{ event.city }} · {{ event.startDateTime | date: 'EEE HH:mm' }}</p>
            <div class="spread">
              <strong>{{ event.price | currency: currency : 'symbol' : '1.0-2' }}</strong>
              @if (event.availableSeats === 0) {
                <span class="badge badge--danger">Sold out</span>
              } @else if (event.availableSeats <= 20) {
                <span class="badge badge--warning">{{ event.availableSeats }} left</span>
              } @else {
                <span class="badge badge--success">Available</span>
              }
            </div>
          </a>
        }
      </div>
      @if (events()!.totalPages > 1) {
        <nav class="pager" aria-label="Pages">
          <button class="btn btn--ghost btn--sm" type="button" [disabled]="page() === 0" (click)="load(page() - 1)">Previous</button>
          <span class="muted small">Page {{ page() + 1 }} of {{ events()!.totalPages }}</span>
          <button class="btn btn--ghost btn--sm" type="button" [disabled]="page() + 1 >= events()!.totalPages" (click)="load(page() + 1)">Next</button>
        </nav>
      }
    }
  `,
  styles: `
    .hero { margin-bottom: 2rem; }
    .hero h1 { font-size: 2rem; }
    .hero p { color: var(--text-muted); max-width: 40rem; }
    .event-card { display: flex; flex-direction: column; gap: 0.5rem; }
    .event-card h3 { margin: 0; }
    .event-card p { margin: 0; }
    .event-card__date { display: flex; align-items: baseline; gap: 0.4rem; color: var(--accent); font-weight: 700; }
    .event-card__day { font-size: 1.6rem; }
    .event-card__month { text-transform: uppercase; font-size: 0.8rem; letter-spacing: 0.06em; }
  `,
})
export class EventsPage {
  private readonly api = inject(ApiService);
  protected readonly currency = environment.currency;
  protected readonly events = signal<Page<TicketflowEvent> | null>(null);
  protected readonly page = signal(0);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.load(0);
  }

  protected load(page: number): void {
    this.error.set(null);
    this.events.set(null);
    this.page.set(page);
    this.api.events(page).subscribe({
      next: (result) => this.events.set(result),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }
}
