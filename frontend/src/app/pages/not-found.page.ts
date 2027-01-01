import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found',
  imports: [RouterLink],
  template: `
    <div class="empty">
      <div class="empty__icon">🧭</div>
      <h1>Page not found</h1>
      <p>This page does not exist, or you are not allowed to see it.</p>
      <a routerLink="/" class="btn btn--primary">Back to events</a>
    </div>
  `,
})
export class NotFoundPage {}
