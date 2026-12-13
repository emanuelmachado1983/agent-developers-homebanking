import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslocoPipe } from '@jsverse/transloco';
import { AuthService } from '../../../../core/auth/auth.service';
import { SessionExpiredService } from '../../../../core/auth/session-expired.service';
import { keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageSwitcherComponent } from '../../../../core/i18n/language-switcher.component';
import { ProblemDetail } from '../../../../core/api/models';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
    LanguageSwitcherComponent,
    TranslocoPipe
  ],
  templateUrl: './login.component.html',
  styleUrl: './login.component.scss'
})
export class LoginComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly sessionExpiredService = inject(SessionExpiredService);

  readonly submitting = signal(false);
  /** Translation key of the error shown above the button. */
  readonly generalError = signal<string | null>(null);
  readonly hidePassword = signal(true);
  readonly justRegistered = signal(false);
  readonly sessionExpired = this.sessionExpiredService.expired;

  readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', [Validators.required]]
  });

  ngOnInit(): void {
    this.justRegistered.set(this.route.snapshot.queryParamMap.get('registered') === '1');
  }

  togglePasswordVisibility(): void {
    this.hidePassword.update((hidden) => !hidden);
  }

  submit(): void {
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }

    this.generalError.set(null);
    this.sessionExpiredService.acknowledge();
    this.submitting.set(true);

    const { email, password } = this.form.getRawValue();

    this.authService.login({ email: email.trim().toLowerCase(), password }).subscribe({
      next: () => {
        this.authService.fetchCurrentUser().subscribe({
          next: () => {
            this.submitting.set(false);
            this.router.navigate(['/accounts']);
          },
          error: () => {
            this.submitting.set(false);
            this.router.navigate(['/accounts']);
          }
        });
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        const problem = error.error as ProblemDetail | undefined;
        this.justRegistered.set(false);
        this.generalError.set(keyForProblemDetail(problem));
      }
    });
  }
}
