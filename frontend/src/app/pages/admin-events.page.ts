import { Component, inject, signal } from '@angular/core';
import { CurrencyPipe, DatePipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../core/api.service';
import { EventStatus, Page, TicketflowEvent } from '../core/models';
import { environment } from '../../environments/environment';

const STATUSES: EventStatus[] = ['DRAFT', 'PUBLISHED', 'CLOSED'];

@Component({
  selector: 'app-admin-events',
  imports: [ReactiveFormsModule, RouterLink, DatePipe, CurrencyPipe],
  template: `
    <div class="page-head spread">
      <div>
        <h1>Manage events</h1>
        <p>Create events as drafts, publish them to open sales, close them when sales end.</p>
      </div>
      <button class="btn btn--primary" type="button" (click)="showForm.set(!showForm())">
        {{ showForm() ? 'Close form' : 'New event' }}
      </button>
    </div>

    @if (showForm()) {
      <form class="card stack" [formGroup]="form" (ngSubmit)="create()" novalidate style="margin-bottom:1.5rem">
        <h2>New event (draft)</h2>
        <div class="form-grid">
          <div class="field span-2">
            <label for="title">Title</label>
            <input id="title" class="input" formControlName="title" maxlength="200" />
          </div>
          <div class="field span-2">
            <label for="description">Description</label>
            <textarea id="description" class="input" rows="3" formControlName="description" maxlength="2000"></textarea>
          </div>
          <div class="field">
            <label for="venue">Venue</label>
            <input id="venue" class="input" formControlName="venue" maxlength="200" />
          </div>
          <div class="field">
            <label for="city">City</label>
            <input id="city" class="input" formControlName="city" maxlength="100" />
          </div>
          <div class="field">
            <label for="start">Date and time</label>
            <input id="start" class="input" type="datetime-local" formControlName="startDateTime" />
            <span class="hint">Local time of the venue; must be in the future.</span>
          </div>
          <div class="field">
            <label for="price">Price per seat ({{ currency }})</label>
            <input id="price" class="input" type="number" min="0" step="0.01" formControlName="price" />
          </div>
          <div class="field">
            <label for="capacity">Capacity</label>
            <input id="capacity" class="input" type="number" min="1" max="100000" formControlName="capacity" />
          </div>
        </div>
        @if (formError()) { <div class="alert alert--error" role="alert">{{ formError() }}</div> }
        <div class="row">
          <button class="btn btn--primary" type="submit" [disabled]="form.invalid || saving()">
            {{ saving() ? 'Creating…' : 'Create draft' }}
          </button>
        </div>
      </form>
    }

    <div class="tabs" role="tablist">
      @for (s of statuses; track s) {
        <button type="button" role="tab" class="tab" [class.tab--active]="status() === s" [attr.aria-selected]="status() === s"
                (click)="select(s)">{{ s }}</button>
      }
    </div>

    @if (actionError()) { <div class="alert alert--error" role="alert" style="margin-bottom:1rem">{{ actionError() }}</div> }

    @if (error()) {
      <div class="alert alert--error" role="alert">{{ error() }}</div>
    } @else if (!events()) {
      <div class="skeleton"></div>
    } @else if (events()!.content.length === 0) {
      <div class="empty card">No {{ status().toLowerCase() }} events.</div>
    } @else {
      <div class="card table-wrap">
        <table class="table">
          <thead>
            <tr><th>Event</th><th>Date</th><th>Price</th><th>Seats</th><th></th></tr>
          </thead>
          <tbody>
            @for (e of events()!.content; track e.id) {
              <tr>
                <td><a [routerLink]="['/events', e.id]">{{ e.title }}</a><br /><span class="muted small">{{ e.venue }}, {{ e.city }}</span></td>
                <td>{{ e.startDateTime | date: 'd MMM y, HH:mm' }}</td>
                <td>{{ e.price | currency: currency : 'symbol' : '1.0-2' }}</td>
                <td>{{ e.capacity - e.availableSeats }} sold / {{ e.capacity }}</td>
                <td class="actions">
                  @if (e.status === 'DRAFT') {
                    <button class="btn btn--primary btn--sm" type="button" [disabled]="busy() === e.id" (click)="publish(e)">Publish</button>
                  }
                  @if (e.status === 'PUBLISHED') {
                    <button class="btn btn--danger btn--sm" type="button" [disabled]="busy() === e.id" (click)="close(e)">Close sales</button>
                  }
                </td>
              </tr>
            }
          </tbody>
        </table>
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
    .tabs { display: flex; gap: 0.25rem; margin-bottom: 1rem; border-bottom: 1px solid var(--border); }
    .tab { font: inherit; font-weight: 600; background: none; border: none; color: var(--text-muted); padding: 0.6rem 1rem; cursor: pointer; border-bottom: 2px solid transparent; }
    .tab--active { color: var(--accent); border-bottom-color: var(--accent); }
    .actions { text-align: right; }
  `,
})
export class AdminEventsPage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder);
  protected readonly currency = environment.currency;
  protected readonly statuses = STATUSES;

  protected readonly status = signal<EventStatus>('DRAFT');
  protected readonly page = signal(0);
  protected readonly events = signal<Page<TicketflowEvent> | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busy = signal<number | null>(null);

  protected readonly showForm = signal(false);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly form = this.fb.nonNullable.group({
    title: ['', [Validators.required, Validators.maxLength(200)]],
    description: [''],
    venue: ['', [Validators.required, Validators.maxLength(200)]],
    city: ['', [Validators.required, Validators.maxLength(100)]],
    startDateTime: ['', Validators.required],
    price: [100, [Validators.required, Validators.min(0)]],
    capacity: [100, [Validators.required, Validators.min(1), Validators.max(100_000)]],
  });

  constructor() {
    this.load(0);
  }

  protected select(status: EventStatus): void {
    this.status.set(status);
    this.load(0);
  }

  protected load(page: number): void {
    this.page.set(page);
    this.events.set(null);
    this.error.set(null);
    this.api.events(page, 20, this.status()).subscribe({
      next: (e) => this.events.set(e),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected create(): void {
    this.saving.set(true);
    this.formError.set(null);
    const v = this.form.getRawValue();
    this.api
      .createEvent({
        ...v,
        description: v.description.trim() || null,
        // datetime-local gives "YYYY-MM-DDTHH:mm": the API wants seconds too.
        startDateTime: v.startDateTime.length === 16 ? `${v.startDateTime}:00` : v.startDateTime,
      })
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.showForm.set(false);
          this.form.reset();
          this.select('DRAFT');
        },
        error: (e) => {
          this.saving.set(false);
          this.formError.set(errorMessage(e));
        },
      });
  }

  protected publish(event: TicketflowEvent): void {
    this.act(event, this.api.publishEvent(event.id));
  }

  protected close(event: TicketflowEvent): void {
    if (!confirm(`Close sales for "${event.title}"? Nobody will be able to book it any more.`)) return;
    this.act(event, this.api.closeEvent(event.id));
  }

  private act(event: TicketflowEvent, call: ReturnType<ApiService['publishEvent']>): void {
    this.busy.set(event.id);
    this.actionError.set(null);
    call.subscribe({
      next: () => {
        this.busy.set(null);
        this.load(this.page());
      },
      error: (e) => {
        this.busy.set(null);
        this.actionError.set(errorMessage(e));
      },
    });
  }
}
