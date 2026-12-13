import { EnvironmentProviders, importProvidersFrom } from '@angular/core';
import { TranslocoTestingModule } from '@jsverse/transloco';
import { LANGUAGE_STORAGE_KEY, Language } from '../app/core/i18n/language.service';
import en from '../../public/assets/i18n/en.json';
import es from '../../public/assets/i18n/es.json';

// The real translation files, so tests assert the texts users see. Never leave a saved language behind.
afterEach(() => localStorage.removeItem(LANGUAGE_STORAGE_KEY));

/** Transloco with the real `en` and `es` files and the given language active (and saved, as a user choice would be). */
export function provideI18nTesting(lang: Language = 'es'): EnvironmentProviders {
  localStorage.setItem(LANGUAGE_STORAGE_KEY, lang);
  return importProvidersFrom(
    TranslocoTestingModule.forRoot({
      langs: { en, es },
      translocoConfig: { availableLangs: ['en', 'es'], defaultLang: lang, fallbackLang: 'en', reRenderOnLangChange: true },
      preloadLangs: true
    })
  );
}

export const EN_TRANSLATIONS: Record<string, unknown> = en;
export const ES_TRANSLATIONS: Record<string, unknown> = es;
