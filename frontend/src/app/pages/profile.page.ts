import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../core/api.service';
import { SessionService } from '../core/session.service';

@Component({
  selector: 'app-profile',
  imports: [ReactiveFormsModule],
  template: `
    <div class="page-head">
      <h1>Profile</h1>
      <p>Your contact details, used for your bookings and notifications.</p>
    </div>
    @if (loadError()) {
      <div class="alert alert--error" role="alert">{{ loadError() }}</div>
    } @else if (loading()) {
      <div class="skeleton"></div>
    } @else {
      <form class="card stack profile" [formGroup]="form" (ngSubmit)="save()" novalidate>
        <div class="form-grid">
          <div class="field">
            <label for="first">First name</label>
            <input id="first" class="input" formControlName="firstName" autocomplete="given-name" />
          </div>
          <div class="field">
            <label for="last">Last name</label>
            <input id="last" class="input" formControlName="lastName" autocomplete="family-name" />
          </div>
          <div class="field span-2">
            <label for="email">Email</label>
            <input id="email" class="input" type="email" formControlName="email" autocomplete="email" />
          </div>
          <div class="field span-2">
            <label for="phone">Phone <span class="muted">(optional)</span></label>
            <input id="phone" class="input" formControlName="phone" autocomplete="tel" />
          </div>
        </div>
        @if (saveError()) { <div class="alert alert--error" role="alert">{{ saveError() }}</div> }
        @if (saved()) { <div class="alert alert--success">Saved.</div> }
        <div class="row">
          <button class="btn btn--primary" type="submit" [disabled]="form.invalid || saving() || form.pristine">
            {{ saving() ? 'Saving…' : 'Save changes' }}
          </button>
          <span class="muted small">Roles: {{ session.roles().join(', ') || '–' }}</span>
        </div>
      </form>
    }
  `,
  styles: `.profile { max-width: 640px; }`,
})
export class ProfilePage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder);
  protected readonly session = inject(SessionService);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly saved = signal(false);
  protected readonly saveError = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    firstName: ['', Validators.required],
    lastName: ['', Validators.required],
    email: ['', [Validators.required, Validators.email]],
    phone: [''],
  });

  constructor() {
    this.api.me().subscribe({
      next: (c) => {
        this.form.reset({ firstName: c.firstName, lastName: c.lastName, email: c.email, phone: c.phone ?? '' });
        this.loading.set(false);
      },
      error: (e) => this.loadError.set(errorMessage(e)),
    });
  }

  protected save(): void {
    this.saving.set(true);
    this.saved.set(false);
    this.saveError.set(null);
    const value = this.form.getRawValue();
    this.api.updateMe({ ...value, phone: value.phone.trim() || null }).subscribe({
      next: (c) => {
        this.saving.set(false);
        this.saved.set(true);
        this.form.reset({ firstName: c.firstName, lastName: c.lastName, email: c.email, phone: c.phone ?? '' });
      },
      error: (e) => {
        this.saving.set(false);
        this.saveError.set(errorMessage(e));
      },
    });
  }
}
