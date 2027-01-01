import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { OidcSecurityService } from 'angular-auth-oidc-client';
import { map, of, switchMap, take } from 'rxjs';
import { Role, SessionService, rolesOf } from './session.service';

/** Signed in, or off to Keycloak (back to the requested page afterwards). */
export const authGuard: CanActivateFn = (_route, state) => {
  const oidc = inject(OidcSecurityService);
  const session = inject(SessionService);
  return oidc.isAuthenticated$.pipe(
    take(1),
    map(({ isAuthenticated }) => {
      if (!isAuthenticated) {
        session.login(state.url);
        return false;
      }
      return true;
    }),
  );
};

/** One of the roles (the API enforces it as well; this only hides pages). */
export function roleGuard(...roles: Role[]): CanActivateFn {
  return (_route, state) => {
    const session = inject(SessionService);
    const oidc = inject(OidcSecurityService);
    const router = inject(Router);
    return oidc.isAuthenticated$.pipe(
      take(1),
      switchMap(({ isAuthenticated }) => {
        if (!isAuthenticated) {
          session.login(state.url);
          return of(false);
        }
        // Read the token now: the session's signals may not be populated yet.
        return oidc.getPayloadFromAccessToken().pipe(
          map((payload) => rolesOf(payload).some((r) => roles.includes(r)) || router.createUrlTree(['/'])),
        );
      }),
    );
  };
}
