import { Component, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';

/** Empty state: message + the action that fixes it (UI-GUIDELINES: States). */
@Component({
  selector: 'app-empty-state',
  standalone: true,
  imports: [MatIconModule],
  template: `
    <div class="empty-state">
      <mat-icon fontSet="material-symbols-outlined" aria-hidden="true">{{ icon() }}</mat-icon>
      <p class="empty-state__message">{{ message() }}</p>
      <ng-content></ng-content>
    </div>
  `,
  styles: `
    .empty-state {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 16px;
      padding: 32px 16px;
      text-align: center;
      color: var(--mat-sys-on-surface-variant, #666);
    }

    .empty-state mat-icon {
      font-size: 48px;
      width: 48px;
      height: 48px;
    }

    .empty-state__message {
      margin: 0;
      font-size: 1rem;
    }
  `
})
export class EmptyStateComponent {
  readonly message = input.required<string>();
  readonly icon = input<string>('inbox');
}
