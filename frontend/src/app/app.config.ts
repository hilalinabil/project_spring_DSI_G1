import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideRouter, withComponentInputBinding, withInMemoryScrolling } from '@angular/router';
import { LogLevel, authInterceptor, provideAuth, withAppInitializerAuthCheck } from 'angular-auth-oidc-client';

import { environment } from '../environments/environment';
import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding(), withInMemoryScrolling({ scrollPositionRestoration: 'top' })),
    // The OIDC interceptor adds "Authorization: Bearer <access token>" to API calls only (secureRoutes).
    provideHttpClient(withInterceptors([authInterceptor()])),
    provideAuth(
      {
        config: {
          authority: environment.authority,
          clientId: environment.clientId,
          redirectUrl: `${window.location.origin}/callback`,
          postLogoutRedirectUri: window.location.origin,
          scope: 'openid profile email',
          // Authorization code flow + PKCE (public client, no secret in the browser).
          responseType: 'code',
          // Renew the access token with the refresh token before it expires.
          silentRenew: true,
          useRefreshToken: true,
          renewTimeBeforeTokenExpiresInSeconds: 30,
          ignoreNonceAfterRefresh: true,
          secureRoutes: [`${environment.apiUrl}/api/`],
          // The library would navigate to "/" after the sign-in callback; CallbackPage
          // navigates instead, back to the page the user was on.
          triggerAuthorizationResultEvent: true,
          // Keycloak issues refresh tokens without the offline_access scope.
          disableRefreshTokenOfflineAccessScopeWarning: true,
          logLevel: LogLevel.Warn,
        },
      },
      // Handles the redirect back from Keycloak (?code=...) before the app starts.
      withAppInitializerAuthCheck(),
    ),
  ],
};
