import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';
import { ApiService } from '../core/api.service';
import { EventLookupService } from '../core/event-lookup.service';
import { Ticket } from '../core/models';
import { CheckInPage } from './check-in.page';

const validTicket: Ticket = {
  id: 1,
  code: 'ABCD2345EFGH',
  bookingId: 10,
  eventId: 20,
  customerId: 30,
  seatIndex: 1,
  status: 'VALID',
  issuedAt: '2026-01-01T00:00:00Z',
  usedAt: null,
};

describe('CheckInPage', () => {
  it('keeps the check-in error visible and refreshes the ticket state', () => {
    const api = {
      ticket: vi.fn().mockReturnValue(of(validTicket)),
      checkIn: vi.fn().mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { message: 'ticket is USED: already checked in' },
            }),
        ),
      ),
    };
    const events = { get: vi.fn().mockReturnValue(of(null)) };

    TestBed.configureTestingModule({
      imports: [CheckInPage],
      providers: [
        { provide: ApiService, useValue: api },
        { provide: EventLookupService, useValue: events },
      ],
    });

    const fixture = TestBed.createComponent(CheckInPage);
    const page = fixture.componentInstance as unknown as {
      code: string;
      error: () => string | null;
      ticket: () => Ticket | null;
      lookup(): void;
      checkIn(): void;
    };

    page.code = validTicket.code;
    page.lookup();
    expect(page.ticket()?.status).toBe('VALID');

    page.checkIn();

    expect(page.error()).toBe('ticket is USED: already checked in');
    expect(page.ticket()?.status).toBe('VALID');
    expect(api.checkIn).toHaveBeenCalledWith(validTicket.code);
    // The lookup refreshes the ticket after a failure, without clearing the error.
    expect(api.ticket).toHaveBeenCalledTimes(2);
  });
});
