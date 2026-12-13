import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslocoPipe } from '@jsverse/transloco';
import { AuthService } from '../../../../core/auth/auth.service';
import { ProblemDetail } from '../../../../core/api/models';
import { keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageSwitcherComponent } from '../../../../core/i18n/language-switcher.component';

@Component({
  selector: 'app-register',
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
  templateUrl: './register.component.html',
  styleUrl: './register.component.scss'
})
export class RegisterComponent {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);

  readonly submitting = signal(false);
  /** Translation key of the error shown above the button. */
  readonly generalError = signal<string | null>(null);
  readonly hidePassword = signal(true);

  readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email, Validators.maxLength(254)]],
    fullName: ['', [Validators.required, Validators.minLength(2), Validators.maxLength(100)]],
    dni: ['', [Validators.required, Validators.pattern(/^\d{7,8}$/)]],
    password: ['', [Validators.required, Validators.minLength(8), Validators.maxLength(72), Validators.pattern(/^(?=.*[A-Za-z])(?=.*\d).+$/)]]
  });

  togglePasswordVisibility(): void {
    this.hidePassword.update((hidden) => !hidden);
  }

  submit(): void {
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }

    this.generalError.set(null);
    this.submitting.set(true);

    const { email, fullName, dni, password } = this.form.getRawValue();

    this.authService.register({ email: email.trim().toLowerCase(), fullName: fullName.trim(), dni, password }).subscribe({
      next: () => {
        this.submitting.set(false);
        this.router.navigate(['/login'], { queryParams: { registered: '1' } });
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.applyServerError(error);
      }
    });
  }

  private applyServerError(error: HttpErrorResponse): void {
    const problem = error.error as ProblemDetail | undefined;

    if (problem?.errors?.length) {
      let mapped = false;
      for (const fieldError of problem.errors) {
        const control = this.form.get(fieldError.field);
        if (control) {
          // Backend text is English Bean Validation: show our own translated message per field (a key).
          control.setErrors({ ...control.errors, server: keyForFieldError(fieldError.field) });
          control.markAsTouched();
          mapped = true;
        }
      }
      if (mapped) {
        return;
      }
      this.generalError.set(keyForProblemDetail(problem));
      return;
    }

    if (problem?.errorCode === 'EMAIL_ALREADY_EXISTS') {
      this.setServerError('email', keyForProblemDetail(problem));
      return;
    }

    if (problem?.errorCode === 'DNI_ALREADY_EXISTS') {
      this.setServerError('dni', keyForProblemDetail(problem));
      return;
    }

    this.generalError.set(keyForProblemDetail(problem));
  }

  private setServerError(field: 'email' | 'dni', messageKey: string): void {
    const control = this.form.controls[field];
    control.setErrors({ server: messageKey });
    control.markAsTouched();
  }
}
