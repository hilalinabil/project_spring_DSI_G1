import { Component, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { catchError, of } from 'rxjs';
import { ApiService, errorMessage } from '../core/api.service';
import { EventLookupService } from '../core/event-lookup.service';
import { TICKET_STATUS } from '../core/format';
import { Ticket, TicketflowEvent } from '../core/models';

const CODE = /^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{12}$/;

@Component({
  selector: 'app-check-in',
  imports: [FormsModule, DatePipe],
  template: `
    <div class="page-head">
      <h1>Check-in</h1>
      <p>Type the code on the customer's ticket, check it, then let them in.</p>
    </div>

    <div class="card stack check">
      <form class="row" (ngSubmit)="lookup()">
        <label for="code" class="sr-only">Ticket code</label>
        <input id="code" name="code" class="input mono code-input" [(ngModel)]="code" placeholder="ABCD2345EFGH"
               maxlength="14" autocomplete="off" autocapitalize="characters" spellcheck="false" />
        <button class="btn btn--ghost" type="submit" [disabled]="busy()">Look up</button>
      </form>

      @if (error()) { <div class="alert alert--error" role="alert">{{ error() }}</div> }

      @if (ticket()) {
        @let t = ticket()!;
        <div class="result" [class.result--ok]="t.status === 'VALID'">
          <div class="spread">
            <span class="mono code">{{ t.code }}</span>
            <span class="badge badge--{{ statuses[t.status].tone }}">{{ statuses[t.status].label }}</span>
          </div>
          <p style="margin:0"><strong>{{ event()?.title ?? 'Event #' + t.eventId }}</strong></p>
          <p class="muted small" style="margin:0">Booking #{{ t.bookingId }} · seat {{ t.seatIndex }}
            @if (t.usedAt) { · checked in {{ t.usedAt | date: 'd MMM, HH:mm:ss' }} }
          </p>
          @if (t.status === 'VALID') {
            <button class="btn btn--primary btn--block" type="button" [disabled]="busy()" (click)="checkIn()">Admit</button>
          } @else if (t.status === 'USED') {
            <div class="alert alert--warning">Already used: do not admit.</div>
          } @else {
            <div class="alert alert--error">Void ticket (booking cancelled): do not admit.</div>
          }
        </div>
      }
      @if (admitted()) { <div class="alert alert--success">Admitted ✓</div> }
    </div>
  `,
  styles: `
    .check { max-width: 560px; }
    .code-input { flex: 1; font-size: 1.15rem; text-transform: uppercase; }
    .result { display: flex; flex-direction: column; gap: 0.6rem; padding: 1rem; border-radius: var(--radius-sm); border: 1px solid var(--border); }
    .result--ok { border-color: var(--success); }
    .code { font-size: 1.15rem; font-weight: 700; }
  `,
})
export class CheckInPage {
  private readonly api = inject(ApiService);
  private readonly events = inject(EventLookupService);
  protected readonly statuses = TICKET_STATUS;
  protected code = '';
  protected readonly ticket = signal<Ticket | null>(null);
  protected readonly event = signal<TicketflowEvent | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly admitted = signal(false);

  private normalized(): string {
    return this.code.replace(/[\s-]/g, '').toUpperCase();
  }

  protected lookup(): void {
    const code = this.normalized();
    this.ticket.set(null);
    this.admitted.set(false);
    this.error.set(null);
    if (!CODE.test(code)) {
      this.error.set('A ticket code is 12 characters (letters and digits 2-9).');
      return;
    }
    this.busy.set(true);
    this.api.ticket(code).subscribe({
      next: (t) => {
        this.busy.set(false);
        this.ticket.set(t);
        this.events.get(t.eventId).subscribe((e) => this.event.set(e));
      },
      error: (e) => {
        this.busy.set(false);
        this.error.set(errorMessage(e));
      },
    });
  }

  protected checkIn(): void {
    const t = this.ticket();
    if (!t) return;
    this.busy.set(true);
    this.api.checkIn(t.code).subscribe({
      next: (used) => {
        this.busy.set(false);
        this.error.set(null);
        this.ticket.set(used);
        this.admitted.set(true);
        this.code = '';
      },
      error: (e) => {
        this.busy.set(false);
        // Keep the reason visible: refresh the ticket's current state without
        // clearing the error (e.g. "already checked in" or "void ticket").
        this.error.set(errorMessage(e));
        this.api.ticket(t.code).pipe(catchError(() => of(null))).subscribe((fresh) => {
          if (fresh) this.ticket.set(fresh);
        });
      },
    });
  }
}
