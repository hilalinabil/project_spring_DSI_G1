import { Routes } from '@angular/router';
import { authGuard, roleGuard } from './core/guards';

export const routes: Routes = [
  { path: '', loadComponent: () => import('./pages/events.page').then((m) => m.EventsPage), title: 'Events · TicketFlow' },
  { path: 'events/:id', loadComponent: () => import('./pages/event.page').then((m) => m.EventPage), title: 'Event · TicketFlow' },
  { path: 'callback', loadComponent: () => import('./pages/callback.page').then((m) => m.CallbackPage) },
  {
    path: 'bookings',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/bookings.page').then((m) => m.BookingsPage),
    title: 'My bookings · TicketFlow',
  },
  {
    path: 'bookings/:id',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/booking.page').then((m) => m.BookingPage),
    title: 'Booking · TicketFlow',
  },
  {
    path: 'tickets',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/tickets.page').then((m) => m.TicketsPage),
    title: 'My tickets · TicketFlow',
  },
  {
    path: 'notifications',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/notifications.page').then((m) => m.NotificationsPage),
    title: 'Notifications · TicketFlow',
  },
  {
    path: 'profile',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/profile.page').then((m) => m.ProfilePage),
    title: 'Profile · TicketFlow',
  },
  {
    path: 'admin/events',
    canActivate: [roleGuard('ADMIN')],
    loadComponent: () => import('./pages/admin-events.page').then((m) => m.AdminEventsPage),
    title: 'Manage events · TicketFlow',
  },
  {
    path: 'staff/check-in',
    canActivate: [roleGuard('STAFF', 'ADMIN')],
    loadComponent: () => import('./pages/check-in.page').then((m) => m.CheckInPage),
    title: 'Check-in · TicketFlow',
  },
  { path: '**', loadComponent: () => import('./pages/not-found.page').then((m) => m.NotFoundPage), title: 'Not found · TicketFlow' },
];
