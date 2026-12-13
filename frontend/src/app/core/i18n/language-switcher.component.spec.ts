import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import { LANGUAGE_STORAGE_KEY } from './language.service';
import { LanguageSwitcherComponent } from './language-switcher.component';

describe('LanguageSwitcherComponent', () => {
  let fixture: ComponentFixture<LanguageSwitcherComponent>;

  function buttons(): HTMLButtonElement[] {
    return Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'));
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [LanguageSwitcherComponent], providers: [provideI18nTesting('es')] });
    fixture = TestBed.createComponent(LanguageSwitcherComponent);
    fixture.detectChanges();
  });

  // AC-009-02
  it('shows ES and EN with the current one marked (aria-pressed) and an accessible group name', () => {
    expect(buttons().map((b) => b.textContent?.trim())).toEqual(['ES', 'EN']);
    expect(buttons().map((b) => b.getAttribute('aria-pressed'))).toEqual(['true', 'false']);
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="group"]')?.getAttribute('aria-label')).toBe('Idioma');
  });

  // AC-009-02, AC-009-03
  it('choosing EN saves it, sets <html lang> and changes the texts without reloading', async () => {
    buttons()[1].click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(localStorage.getItem(LANGUAGE_STORAGE_KEY)).toBe('en');
    expect(document.documentElement.lang).toBe('en');
    expect(buttons().map((b) => b.getAttribute('aria-pressed'))).toEqual(['false', 'true']);
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="group"]')?.getAttribute('aria-label')).toBe('Language');
  });
});
