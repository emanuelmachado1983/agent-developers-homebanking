import { Component, inject } from '@angular/core';
import { TranslocoPipe } from '@jsverse/transloco';
import { LanguageService, SUPPORTED_LANGUAGES } from './language.service';

/** ES / EN selector (app bar, login and register). Keyboard usable; the current language is `aria-pressed`. */
@Component({
  selector: 'app-language-switcher',
  standalone: true,
  imports: [TranslocoPipe],
  template: `
    <div class="hb-lang" role="group" [attr.aria-label]="'common.language.label' | transloco">
      @for (lang of languages; track lang) {
        <button
          type="button"
          class="hb-lang__button"
          [class.hb-lang__button--active]="language.active() === lang"
          [attr.aria-pressed]="language.active() === lang"
          [attr.lang]="lang"
          [attr.aria-label]="'common.language.' + lang | transloco"
          (click)="language.set(lang)"
        >
          {{ lang === 'es' ? 'ES' : 'EN' }}
        </button>
      }
    </div>
  `,
  styles: `
    .hb-lang {
      display: inline-flex;
      border: 1px solid currentColor;
      border-radius: 8px;
      overflow: hidden;
    }

    .hb-lang__button {
      min-width: 44px;
      min-height: 44px;
      padding: 0 8px;
      border: 0;
      background: transparent;
      color: inherit;
      font: inherit;
      font-size: 0.875rem;
      font-weight: 500;
      letter-spacing: 0.04em;
      cursor: pointer;
    }

    .hb-lang__button + .hb-lang__button {
      border-left: 1px solid currentColor;
    }

    .hb-lang__button--active {
      background: var(--hb-lang-active-bg, var(--mat-sys-primary, #1f4e8c));
      color: var(--hb-lang-active-fg, var(--mat-sys-on-primary, #ffffff));
      font-weight: 700;
    }

    .hb-lang__button:focus-visible {
      outline: 3px solid currentColor;
      outline-offset: -3px;
    }
  `
})
export class LanguageSwitcherComponent {
  readonly language = inject(LanguageService);
  readonly languages = SUPPORTED_LANGUAGES;
}
