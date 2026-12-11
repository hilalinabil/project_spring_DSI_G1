import { Injectable, inject } from '@angular/core';
import { Observable, catchError, of, shareReplay } from 'rxjs';
import { ApiService } from './api.service';
import { TicketflowEvent } from './models';

/**
 * Event details for pages that only hold an eventId (bookings, tickets).
 * Cached per page load; null when the event is not visible any more
 * (e.g. closed: the public API only shows published events).
 */
@Injectable({ providedIn: 'root' })
export class EventLookupService {
  private readonly api = inject(ApiService);
  private readonly cache = new Map<number, Observable<TicketflowEvent | null>>();

  get(id: number): Observable<TicketflowEvent | null> {
    let event = this.cache.get(id);
    if (!event) {
      event = this.api.event(id).pipe(
        catchError(() => of(null)),
        shareReplay(1),
      );
      this.cache.set(id, event);
    }
    return event;
  }
}
