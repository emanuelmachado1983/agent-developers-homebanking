import { TestBed } from '@angular/core/testing';
import { TranslocoService } from '@jsverse/transloco';
import { throwError } from 'rxjs';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import { LANGUAGE_STORAGE_KEY, LanguageService, detectInitialLanguage } from './language.service';

describe('LanguageService', () => {
  let browserLanguage: jasmine.Spy<() => string>;

  beforeEach(() => {
    browserLanguage = spyOnProperty(navigator, 'language', 'get');
  });

  /** Creates the service as the app does on start, with the given saved value and browser language. */
  function create(saved: string | null, browser: string | undefined): LanguageService {
    // provideI18nTesting saves a language; replace it with the case under test.
    TestBed.configureTestingModule({ providers: [provideI18nTesting('es')] });
    localStorage.removeItem(LANGUAGE_STORAGE_KEY);
    if (saved !== null) {
      localStorage.setItem(LANGUAGE_STORAGE_KEY, saved);
    }
    browserLanguage.and.returnValue(browser as string);
    return TestBed.inject(LanguageService);
  }

  describe('detectInitialLanguage', () => {
    // AC-009-01
    it('es-AR and es are Spanish; en-US, fr and anything else are English', () => {
      expect(detectInitialLanguage(null, 'es-AR')).toBe('es');
      expect(detectInitialLanguage(null, 'es')).toBe('es');
      expect(detectInitialLanguage(null, 'ES-ar')).toBe('es');
      expect(detectInitialLanguage(null, 'en-US')).toBe('en');
      expect(detectInitialLanguage(null, 'fr')).toBe('en');
      expect(detectInitialLanguage(null, '')).toBe('en');
      expect(detectInitialLanguage(null, undefined)).toBe('en');
    });

    // AC-009-02
    it('a saved en/es value wins over the browser language', () => {
      expect(detectInitialLanguage('en', 'es-AR')).toBe('en');
      expect(detectInitialLanguage('es', 'en-US')).toBe('es');
    });

    it('ignores an invalid saved value', () => {
      expect(detectInitialLanguage('fr', 'es-AR')).toBe('es');
      expect(detectInitialLanguage('', 'en-US')).toBe('en');
      expect(detectInitialLanguage('EN', 'es')).toBe('es');
    });
  });

  describe('initial language of the service', () => {
    // AC-009-01
    it('follows navigator.language on a first visit', () => {
      expect(create(null, 'es-AR').active()).toBe('es');
      TestBed.resetTestingModule();
      expect(create(null, 'en-US').active()).toBe('en');
      TestBed.resetTestingModule();
      expect(create(null, 'fr').active()).toBe('en');
    });

    // AC-009-02
    it('uses the language saved in localStorage over the browser one', () => {
      expect(create('en', 'es-AR').active()).toBe('en');
    });

    it('ignores an invalid saved value', () => {
      expect(create('klingon', 'es-AR').active()).toBe('es');
    });

    it('sets <html lang> and the Transloco language on start', () => {
      const service = create(null, 'es-AR');
      expect(service.active()).toBe('es');
      expect(document.documentElement.lang).toBe('es');
      expect(TestBed.inject(TranslocoService).getActiveLang()).toBe('es');
    });
  });

  describe('set', () => {
    // AC-009-02, AC-009-03
    it('saves the choice, changes the active language and sets <html lang>', () => {
      const service = create(null, 'es-AR');

      service.set('en');

      expect(localStorage.getItem(LANGUAGE_STORAGE_KEY)).toBe('en');
      expect(service.active()).toBe('en');
      expect(document.documentElement.lang).toBe('en');
      expect(TestBed.inject(TranslocoService).getActiveLang()).toBe('en');
      expect(TestBed.inject(TranslocoService).translate('layout.logout')).toBe('Log out');

      service.set('es');

      expect(localStorage.getItem(LANGUAGE_STORAGE_KEY)).toBe('es');
      expect(service.active()).toBe('es');
      expect(document.documentElement.lang).toBe('es');
      expect(TestBed.inject(TranslocoService).translate('layout.logout')).toBe('Cerrar sesión');
    });

    it('keeps the current language and saves nothing when the translations fail to load', () => {
      const service = create(null, 'es-AR');
      spyOn(TestBed.inject(TranslocoService), 'load').and.returnValue(throwError(() => new Error('network')));

      expect(() => service.set('en')).not.toThrow();

      expect(service.active()).toBe('es');
      expect(document.documentElement.lang).toBe('es');
      expect(localStorage.getItem(LANGUAGE_STORAGE_KEY)).toBeNull();
    });

    it('ignores an unsupported language', () => {
      const service = create(null, 'es-AR');
      service.set('fr' as 'en');
      expect(service.active()).toBe('es');
      expect(localStorage.getItem(LANGUAGE_STORAGE_KEY)).toBeNull();
    });
  });
});
