import { Component, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../core/api.service';
import { NOTIFICATION_ICON } from '../core/format';
import { AppNotification, Page } from '../core/models';

@Component({
  selector: 'app-notifications',
  imports: [RouterLink, DatePipe],
  template: `
    <div class="page-head spread">
      <div>
        <h1>Notifications</h1>
        <p>Updates about your bookings and payments.</p>
      </div>
      <button class="btn btn--ghost btn--sm" type="button" (click)="load(0)">Refresh</button>
    </div>
    @if (error()) {
      <div class="alert alert--error" role="alert">{{ error() }}</div>
    } @else if (!items()) {
      <div class="skeleton"></div>
    } @else if (items()!.content.length === 0) {
      <div class="empty card"><div class="empty__icon">🔔</div>Nothing yet.</div>
    } @else {
      <ul class="card list">
        @for (n of items()!.content; track n.id) {
          <li class="item">
            <span class="item__icon" aria-hidden="true">{{ icons[n.type] }}</span>
            <div class="item__body">
              <p>{{ n.message }}</p>
              <span class="muted small">{{ n.createdAt | date: 'd MMM y, HH:mm' }}
                @if (n.bookingId) { · <a [routerLink]="['/bookings', n.bookingId]">booking #{{ n.bookingId }}</a> }
              </span>
            </div>
          </li>
        }
      </ul>
      @if (items()!.totalPages > 1) {
        <nav class="pager" aria-label="Pages">
          <button class="btn btn--ghost btn--sm" type="button" [disabled]="page() === 0" (click)="load(page() - 1)">Newer</button>
          <span class="muted small">Page {{ page() + 1 }} of {{ items()!.totalPages }}</span>
          <button class="btn btn--ghost btn--sm" type="button" [disabled]="page() + 1 >= items()!.totalPages" (click)="load(page() + 1)">Older</button>
        </nav>
      }
    }
  `,
  styles: `
    .list { list-style: none; margin: 0; padding: 0; }
    .item { display: flex; gap: 0.9rem; padding: 1rem 1.25rem; border-bottom: 1px solid var(--border); }
    .item:last-child { border-bottom: none; }
    .item__icon { font-size: 1.2rem; width: 1.5rem; text-align: center; }
    .item__body p { margin: 0 0 0.2rem; }
  `,
})
export class NotificationsPage {
  private readonly api = inject(ApiService);
  protected readonly icons = NOTIFICATION_ICON;
  protected readonly items = signal<Page<AppNotification> | null>(null);
  protected readonly page = signal(0);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.load(0);
  }

  protected load(page: number): void {
    this.page.set(page);
    this.items.set(null);
    this.error.set(null);
    this.api.myNotifications(page).subscribe({
      next: (n) => this.items.set(n),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }
}
