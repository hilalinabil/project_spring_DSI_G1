import { Injectable, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { OidcSecurityService } from 'angular-auth-oidc-client';
import { map, switchMap, of } from 'rxjs';

export type Role = 'CUSTOMER' | 'STAFF' | 'ADMIN';
const ROLES: readonly Role[] = ['CUSTOMER', 'STAFF', 'ADMIN'];

/** TicketFlow realm roles of an access token's payload (Keycloak: realm_access.roles). */
export function rolesOf(payload: Record<string, unknown> | null | undefined): Role[] {
  const access = payload?.['realm_access'] as { roles?: unknown } | undefined;
  const roles = access?.roles;
  if (!Array.isArray(roles)) return [];
  return roles.filter((r): r is Role => typeof r === 'string' && (ROLES as readonly string[]).includes(r));
}

/**
 * Who is signed in, from the Keycloak access token. The roles shown here only
 * drive the UI (menus, guards): the gateway and the services enforce them.
 */
@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly oidc = inject(OidcSecurityService);

  /** False until the first checkAuth() completes (avoids a "signed out" flash). */
  readonly ready = signal(false);

  readonly authenticated = computed(() => this.oidc.authenticated().isAuthenticated);

  private readonly claims = toSignal(
    this.oidc.isAuthenticated$.pipe(
      switchMap(({ isAuthenticated }) =>
        isAuthenticated ? this.oidc.getPayloadFromAccessToken() : of(null),
      ),
      map((payload) => (payload ?? null) as Record<string, unknown> | null),
    ),
    { initialValue: null },
  );

  readonly roles = computed<Role[]>(() => rolesOf(this.claims()));

  readonly displayName = computed(() => {
    const c = this.claims();
    if (!c) return '';
    return (c['given_name'] as string) || (c['preferred_username'] as string) || (c['email'] as string) || '';
  });

  readonly isAdmin = computed(() => this.roles().includes('ADMIN'));
  readonly isStaff = computed(() => this.roles().includes('STAFF') || this.isAdmin());

  hasRole(role: Role): boolean {
    return this.roles().includes(role);
  }

  /** Redirects to Keycloak; comes back to the current page after sign-in. */
  login(returnTo: string = location.pathname + location.search): void {
    sessionStorage.setItem('ticketflow.returnTo', returnTo);
    this.oidc.authorize();
  }

  register(): void {
    sessionStorage.setItem('ticketflow.returnTo', location.pathname);
    // Keycloak shows its registration form when prompt=create.
    this.oidc.authorize(undefined, { customParams: { prompt: 'create' } });
  }

  logout(): void {
    this.oidc.logoffAndRevokeTokens().subscribe();
  }

  /** Where to go after the sign-in redirect (and forget it). */
  takeReturnTo(): string | null {
    const value = sessionStorage.getItem('ticketflow.returnTo');
    sessionStorage.removeItem('ticketflow.returnTo');
    return value && value.startsWith('/') && !value.startsWith('//') ? value : null;
  }
}
