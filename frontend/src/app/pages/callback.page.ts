import { Component, OnInit, inject } from '@angular/core';
import { Router } from '@angular/router';
import { OidcSecurityService } from 'angular-auth-oidc-client';
import { take } from 'rxjs';
import { SessionService } from '../core/session.service';

/** Back from Keycloak: the app initializer has already exchanged the code; go where the user was going. */
@Component({
  selector: 'app-callback',
  template: `<p class="muted">Signing you in…</p>`,
})
export class CallbackPage implements OnInit {
  private readonly oidc = inject(OidcSecurityService);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  ngOnInit(): void {
    this.oidc.isAuthenticated$.pipe(take(1)).subscribe(({ isAuthenticated }) => {
      const target = isAuthenticated ? (this.session.takeReturnTo() ?? '/') : '/';
      this.router.navigateByUrl(target, { replaceUrl: true });
    });
  }
}
