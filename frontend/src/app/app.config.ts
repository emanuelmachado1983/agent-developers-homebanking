import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, inject, provideAppInitializer, provideZoneChangeDetection } from '@angular/core';
import { MatDatepickerIntl } from '@angular/material/datepicker';
import { MatIconRegistry } from '@angular/material/icon';
import { MatPaginatorIntl } from '@angular/material/paginator';
import { MAT_SNACK_BAR_DEFAULT_OPTIONS } from '@angular/material/snack-bar';
import { MatStepperIntl } from '@angular/material/stepper';
import { provideAnimationsAsync } from '@angular/platform-browser/animations/async';
import { provideRouter } from '@angular/router';
import { catchError, firstValueFrom, of } from 'rxjs';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth/auth.interceptor';
import { errorInterceptor } from './core/auth/error.interceptor';
import { LanguageService } from './core/i18n/language.service';
import { TranslatedDatepickerIntl, TranslatedPaginatorIntl, TranslatedStepperIntl } from './core/i18n/material-intl';
import { provideAppTransloco } from './core/i18n/transloco-loader';

export const appConfig: ApplicationConfig = {
  providers: [
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(routes),
    provideHttpClient(withInterceptors([authInterceptor, errorInterceptor])),
    provideAnimationsAsync(),
    provideAppTransloco(),
    // Formats follow the active language (LanguageService), not LOCALE_ID, which cannot change at runtime.
    { provide: MatPaginatorIntl, useClass: TranslatedPaginatorIntl },
    { provide: MatStepperIntl, useClass: TranslatedStepperIntl },
    { provide: MatDatepickerIntl, useClass: TranslatedDatepickerIntl },
    // Snackbars: 4.5 s and announced politely to screen readers (aria-live).
    { provide: MAT_SNACK_BAR_DEFAULT_OPTIONS, useValue: { duration: 4500, politeness: 'polite' } },
    // Sets the language (and <html lang>) and loads its translations before the first render.
    provideAppInitializer(() => firstValueFrom(inject(LanguageService).ready().pipe(catchError(() => of(null))))),
    provideAppInitializer(() => {
      const registry = inject(MatIconRegistry);
      registry.setDefaultFontSetClass('material-symbols-outlined');
    })
  ]
};
