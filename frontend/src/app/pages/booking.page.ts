import { Component, DestroyRef, computed, effect, inject, input, signal } from '@angular/core';
import { CurrencyPipe, DatePipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription, catchError, of, timer } from 'rxjs';
import { ApiService, errorMessage } from '../core/api.service';
import { EventLookupService } from '../core/event-lookup.service';
import { BOOKING_STATUS, CANCELLATION_REASON, PAYMENT_STATUS, TICKET_STATUS, groupCardNumber } from '../core/format';
import { Booking, Payment, Ticket, TicketflowEvent } from '../core/models';
import { environment } from '../../environments/environment';

/** How often / how long to re-read a booking whose next step happens asynchronously (Kafka). */
const POLL_EVERY_MS = 1500;
const POLL_FOR_MS = 30_000;

@Component({
  selector: 'app-booking',
  imports: [RouterLink, DatePipe, CurrencyPipe, ReactiveFormsModule],
  template: `
    <a routerLink="/bookings" class="small">← My bookings</a>

    @if (loadError()) {
      <div class="alert alert--error" role="alert" style="margin-top:1rem">{{ loadError() }}</div>
    } @else if (!booking()) {
      <div class="skeleton" style="margin-top:1rem; min-height:260px"></div>
    } @else {
      @let b = booking()!;
      <div class="two-col" style="margin-top:1rem">
        <div class="stack">
          <section class="card stack">
            <div class="spread">
              <div>
                <p class="muted small" style="margin:0">Booking #{{ b.id }}</p>
                <h1>{{ event()?.title ?? 'Event #' + b.eventId }}</h1>
                @if (event()) {
                  <p class="muted" style="margin:0">{{ event()!.startDateTime | date: 'EEEE d MMMM y · HH:mm' }} · {{ event()!.venue }}, {{ event()!.city }}</p>
                }
              </div>
              <span class="badge badge--{{ statuses[b.status].tone }}">{{ statuses[b.status].label }}</span>
            </div>
            <dl class="dl">
              <dt>Seats</dt><dd>{{ b.quantity }} × {{ b.unitPrice | currency: currency : 'symbol' : '1.0-2' }}</dd>
              <dt>Total</dt><dd>{{ b.totalPrice | currency: currency : 'symbol' : '1.0-2' }}</dd>
              <dt>Booked</dt><dd>{{ b.createdAt | date: 'd MMM y, HH:mm' }}</dd>
              @if (payment()?.status === 'SUCCEEDED' || payment()?.status === 'REFUNDED') {
                <dt>Paid</dt><dd>{{ payment()!.paidAt | date: 'd MMM y, HH:mm' }} · card •••• {{ payment()!.cardLast4 }}</dd>
              }
              @if (payment()) {
                <dt>Payment</dt><dd><span class="badge badge--{{ paymentStatuses[payment()!.status].tone }}">{{ paymentStatuses[payment()!.status].label }}</span></dd>
              }
            </dl>
            @if (b.status === 'CANCELLED' && b.cancellationReason) {
              <div class="alert alert--info">{{ reasons[b.cancellationReason] }}.
                @if (payment()?.status === 'REFUNDED') { Your payment has been refunded. }
              </div>
            }
            @if (b.status === 'RESERVING') {
              <div class="alert alert--info">Reserving your seats…</div>
            }
          </section>

          @if (b.status === 'CONFIRMED') {
            <section class="card stack">
              <h2>Your tickets</h2>
              @if (tickets().length === 0) {
                <p class="muted">Issuing your tickets…</p>
              } @else {
                <div class="tickets">
                  @for (t of tickets(); track t.id) {
                    <div class="ticket">
                      <div class="spread">
                        <span class="muted small">Seat {{ t.seatIndex }}</span>
                        <span class="badge badge--{{ ticketStatuses[t.status].tone }}">{{ ticketStatuses[t.status].label }}</span>
                      </div>
                      <div class="mono ticket__code">{{ t.code }}</div>
                      <span class="muted small">Show this code at the entrance</span>
                    </div>
                  }
                </div>
              }
            </section>
          }
        </div>

        <aside class="stack">
          @if (b.status === 'PENDING_PAYMENT' && payment()?.status === 'PENDING') {
            <section class="card stack">
              <div class="spread">
                <h2 style="margin:0">Payment</h2>
                @if (remaining() !== null) {
                  <span class="badge" [class.badge--warning]="remaining()! > 0" [class.badge--danger]="remaining()! <= 0">
                    {{ remaining()! > 0 ? countdown() + ' left' : 'Time is up' }}
                  </span>
                }
              </div>
              <form [formGroup]="card" (ngSubmit)="pay()" class="stack" novalidate>
                <div class="field">
                  <label for="holder">Name on card</label>
                  <input id="holder" class="input" formControlName="cardHolder" autocomplete="cc-name" />
                </div>
                <div class="field">
                  <label for="number">Card number</label>
                  <input id="number" class="input mono" formControlName="cardNumber" inputmode="numeric" autocomplete="cc-number"
                         placeholder="4242 4242 4242 4242" (input)="formatCardNumber()" />
                </div>
                <div class="row">
                  <div class="field" style="flex:1">
                    <label for="expiry">Expiry</label>
                    <input id="expiry" class="input" formControlName="expiry" placeholder="MM/YY" autocomplete="cc-exp" maxlength="5" />
                  </div>
                  <div class="field" style="flex:1">
                    <label for="cvc">CVC</label>
                    <input id="cvc" class="input" formControlName="cvc" inputmode="numeric" autocomplete="cc-csc" maxlength="4" />
                  </div>
                </div>
                @if (payError()) { <div class="alert alert--error" role="alert">{{ payError() }}</div> }
                <button class="btn btn--primary btn--block" type="submit" [disabled]="paying() || card.invalid || remaining() === 0">
                  {{ paying() ? 'Processing…' : 'Pay ' + (b.totalPrice | currency: currency : 'symbol' : '1.0-2') }}
                </button>
                <p class="muted small" style="margin:0">Simulated payment: 4242 4242 4242 4242 works; cards ending in 0002 are declined.</p>
              </form>
            </section>
          }
          @if (b.status === 'PENDING_PAYMENT' && !payment() && !paid()) {
            <div class="card muted">Preparing your payment…</div>
          }
          @if (paid() && b.status === 'PENDING_PAYMENT') {
            <div class="alert alert--success">Payment accepted, confirming your booking…</div>
          }

          @if (b.status === 'PENDING_PAYMENT' || b.status === 'CONFIRMED') {
            <section class="card stack">
              <h3 style="margin:0">Cancel booking</h3>
              <p class="muted small" style="margin:0">
                {{ b.status === 'CONFIRMED' ? 'Your tickets will be voided and your payment refunded.' : 'Your seats will be released.' }}
              </p>
              @if (cancelError()) { <div class="alert alert--error" role="alert">{{ cancelError() }}</div> }
              @if (confirmingCancel()) {
                <div class="row">
                  <button class="btn btn--danger btn--sm" type="button" [disabled]="cancelling()" (click)="cancel()">Yes, cancel it</button>
                  <button class="btn btn--ghost btn--sm" type="button" (click)="confirmingCancel.set(false)">Keep it</button>
                </div>
              } @else {
                <button class="btn btn--danger btn--sm" type="button" (click)="confirmingCancel.set(true)">Cancel booking</button>
              }
            </section>
          }
        </aside>
      </div>
    }
  `,
  styles: `
    .tickets { display: grid; gap: 0.75rem; grid-template-columns: repeat(auto-fill, minmax(200px, 1fr)); }
    .ticket { border: 1px dashed var(--border); border-radius: var(--radius-sm); padding: 0.9rem; display: flex; flex-direction: column; gap: 0.35rem; background: var(--surface-muted); }
    .ticket__code { font-size: 1.15rem; font-weight: 700; }
  `,
})
export class BookingPage {
  readonly id = input.required<string>();

  private readonly api = inject(ApiService);
  private readonly lookup = inject(EventLookupService);
  private readonly fb = inject(FormBuilder);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly currency = environment.currency;
  protected readonly statuses = BOOKING_STATUS;
  protected readonly paymentStatuses = PAYMENT_STATUS;
  protected readonly ticketStatuses = TICKET_STATUS;
  protected readonly reasons = CANCELLATION_REASON;

  protected readonly booking = signal<Booking | null>(null);
  protected readonly event = signal<TicketflowEvent | null>(null);
  protected readonly payment = signal<Payment | null>(null);
  protected readonly tickets = signal<Ticket[]>([]);
  protected readonly loadError = signal<string | null>(null);

  protected readonly paying = signal(false);
  protected readonly paid = signal(false);
  protected readonly payError = signal<string | null>(null);
  protected readonly cancelling = signal(false);
  protected readonly confirmingCancel = signal(false);
  protected readonly cancelError = signal<string | null>(null);

  private readonly now = signal(Date.now());
  protected readonly remaining = computed(() => {
    const expiresAt = this.booking()?.expiresAt;
    return expiresAt ? Math.max(0, new Date(expiresAt).getTime() - this.now()) : null;
  });
  protected readonly countdown = computed(() => {
    const ms = this.remaining() ?? 0;
    const m = Math.floor(ms / 60_000);
    const s = Math.floor((ms % 60_000) / 1000);
    return `${m}:${s.toString().padStart(2, '0')}`;
  });

  protected readonly card = this.fb.nonNullable.group({
    cardHolder: ['', [Validators.required, Validators.maxLength(100)]],
    cardNumber: ['', [Validators.required, Validators.pattern(/^[0-9 ]{12,23}$/)]],
    expiry: ['', [Validators.required, Validators.pattern(/^(0[1-9]|1[0-2])\/[0-9]{2}$/)]],
    cvc: ['', [Validators.required, Validators.pattern(/^[0-9]{3,4}$/)]],
  });

  private poll?: Subscription;

  constructor() {
    const clock = timer(0, 1000).subscribe(() => this.now.set(Date.now()));
    this.destroyRef.onDestroy(() => {
      clock.unsubscribe();
      this.poll?.unsubscribe();
    });
    effect(() => {
      const id = Number(this.id());
      this.booking.set(null);
      this.refresh(id, true);
    });
  }

  /** Re-reads the booking and what depends on its status. */
  private refresh(id: number, first = false): void {
    this.api.booking(id).subscribe({
      next: (booking) => {
        this.booking.set(booking);
        if (first) {
          this.lookup.get(booking.eventId).subscribe((event) => this.event.set(event));
        }
        if (booking.status !== 'RESERVING') {
          this.api.payment(id).pipe(catchError(() => of(null))).subscribe((p) => this.payment.set(p));
        }
        if (booking.status === 'CONFIRMED') {
          this.api.ticketsOfBooking(id).pipe(catchError(() => of([] as Ticket[]))).subscribe((t) => this.tickets.set(t));
        }
        if (first && this.isSettling(booking)) {
          this.startPolling(id);
        }
      },
      error: (e) => this.loadError.set(errorMessage(e)),
    });
  }

  /**
   * States whose next step happens asynchronously (Kafka): RESERVING; awaiting
   * payment while payment-service has not opened the payment yet, or after
   * paying until the booking is confirmed; confirmed until the tickets exist.
   */
  private isSettling(booking: Booking): boolean {
    return booking.status === 'RESERVING'
      || booking.status === 'PENDING_PAYMENT' && (this.paid() || this.payment() === null)
      || booking.status === 'CONFIRMED' && this.tickets().length === 0;
  }

  private startPolling(id: number): void {
    this.poll?.unsubscribe();
    const started = Date.now();
    this.poll = timer(POLL_EVERY_MS, POLL_EVERY_MS).subscribe(() => {
      const booking = this.booking();
      if (Date.now() - started > POLL_FOR_MS || (booking && !this.isSettling(booking))) {
        this.poll?.unsubscribe();
        return;
      }
      this.refresh(id);
    });
  }

  protected formatCardNumber(): void {
    const control = this.card.controls.cardNumber;
    control.setValue(groupCardNumber(control.value), { emitEvent: false });
  }

  protected pay(): void {
    const booking = this.booking();
    if (!booking || this.card.invalid) return;
    this.paying.set(true);
    this.payError.set(null);
    this.api.pay(booking.id, this.card.getRawValue()).subscribe({
      next: (payment) => {
        this.paying.set(false);
        this.paid.set(true);
        this.payment.set(payment);
        this.card.reset();
        this.startPolling(booking.id);
      },
      error: (e) => {
        this.paying.set(false);
        this.payError.set(errorMessage(e));
        this.api.payment(booking.id).pipe(catchError(() => of(null))).subscribe((p) => p && this.payment.set(p));
      },
    });
  }

  protected cancel(): void {
    const booking = this.booking();
    if (!booking) return;
    this.cancelling.set(true);
    this.cancelError.set(null);
    this.api.cancelBooking(booking.id).subscribe({
      next: (cancelled) => {
        this.cancelling.set(false);
        this.confirmingCancel.set(false);
        this.booking.set(cancelled);
        this.tickets.set([]);
        // Refund and voided tickets happen asynchronously: refresh the payment shortly after.
        timer(2000).subscribe(() => this.refresh(booking.id));
      },
      error: (e) => {
        this.cancelling.set(false);
        this.cancelError.set(errorMessage(e));
      },
    });
  }
}
