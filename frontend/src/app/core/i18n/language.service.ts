import { DOCUMENT } from '@angular/common';
import { Injectable, inject, signal } from '@angular/core';
import { TranslocoService } from '@jsverse/transloco';

export type Language = 'en' | 'es';

export const SUPPORTED_LANGUAGES: readonly Language[] = ['es', 'en'];
export const LANGUAGE_STORAGE_KEY = 'hb.lang';

export function isLanguage(value: unknown): value is Language {
  return value === 'en' || value === 'es';
}

/** Saved choice (if valid) wins; otherwise a browser language starting with "es" is Spanish and anything else English. */
export function detectInitialLanguage(saved: string | null | undefined, browser: string | null | undefined): Language {
  if (isLanguage(saved)) {
    return saved;
  }
  return (browser ?? '').toLowerCase().startsWith('es') ? 'es' : 'en';
}

/**
 * Owns the active language: detection, persistence (`localStorage`), `<html lang>` and the Transloco active language.
 * Components never read `localStorage` or `navigator.language` for this.
 */
@Injectable({ providedIn: 'root' })
export class LanguageService {
  private readonly transloco = inject(TranslocoService);
  private readonly document = inject(DOCUMENT);

  private readonly activeSignal = signal<Language>(detectInitialLanguage(this.readSaved(), this.readBrowserLanguage()));
  readonly active = this.activeSignal.asReadonly();

  constructor() {
    this.apply(this.activeSignal());
  }

  /** Loads the translations of the initial language (used before the first render). */
  ready() {
    return this.transloco.load(this.activeSignal());
  }

  /** Saves the choice and switches every text, number and date without reloading. */
  set(language: Language): void {
    if (!isLanguage(language)) {
      return;
    }
    // Switch and save only when the translations are loaded, so no screen ever shows missing keys.
    this.transloco.load(language).subscribe({
      next: () => {
        this.save(language);
        this.apply(language);
        this.activeSignal.set(language);
      },
      error: () => {
        // Keep the current language; nothing was saved.
      }
    });
  }

  private apply(language: Language): void {
    this.transloco.setActiveLang(language);
    this.document.documentElement.lang = language;
  }

  private readSaved(): string | null {
    try {
      return localStorage.getItem(LANGUAGE_STORAGE_KEY);
    } catch {
      return null;
    }
  }

  private save(language: Language): void {
    try {
      localStorage.setItem(LANGUAGE_STORAGE_KEY, language);
    } catch {
      // Storage unavailable (private mode): the choice only lives until the page is closed.
    }
  }

  private readBrowserLanguage(): string | null {
    return typeof navigator === 'undefined' ? null : navigator.language;
  }
}
