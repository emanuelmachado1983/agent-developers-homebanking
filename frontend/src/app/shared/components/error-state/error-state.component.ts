import { Component, input, output } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';

/** Error state: readable Spanish message, retry action when it makes sense (UI-GUIDELINES: States). */
@Component({
  selector: 'app-error-state',
  standalone: true,
  imports: [MatButtonModule, MatIconModule],
  template: `
    <div class="error-state" role="alert">
      <mat-icon fontSet="material-symbols-outlined" aria-hidden="true" color="error">error</mat-icon>
      <p class="error-state__message">{{ message() }}</p>
      @if (showRetry()) {
        <button mat-stroked-button color="primary" type="button" (click)="retry.emit()">
          Reintentar
        </button>
      }
    </div>
  `,
  styles: `
    .error-state {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 16px;
      padding: 32px 16px;
      text-align: center;
    }

    .error-state mat-icon {
      font-size: 48px;
      width: 48px;
      height: 48px;
    }

    .error-state__message {
      margin: 0;
      font-size: 1rem;
    }
  `
})
export class ErrorStateComponent {
  readonly message = input.required<string>();
  readonly showRetry = input<boolean>(true);
  readonly retry = output<void>();
}
