import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { ProblemDetail } from '../../../../core/api/models';
import { AuthService } from '../../../../core/auth/auth.service';
import { RegisterComponent } from './register.component';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';

function problemResponse(status: number, errorCode: string, errors?: ProblemDetail['errors']): HttpErrorResponse {
  const error: ProblemDetail = { type: 'about:blank', title: 'x', status, detail: 'x', errorCode, errors };
  return new HttpErrorResponse({ status, error });
}

describe('RegisterComponent', () => {
  let fixture: ComponentFixture<RegisterComponent>;
  let component: RegisterComponent;
  let register: jasmine.Spy;
  let navigate: jasmine.Spy;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function fillValid(): void {
    component.form.setValue({ email: 'ana@example.com', fullName: 'Ana Pérez', dni: '30111222', password: 'Clave1234' });
  }

  function submit(): void {
    component.submit();
    fixture.detectChanges();
  }

  function fieldError(controlName: string): string | undefined {
    const field = root().querySelector(`input[formControlName="${controlName}"]`)?.closest('mat-form-field');
    return field?.querySelector('mat-error')?.textContent?.trim();
  }

  beforeEach(() => {
    register = jasmine.createSpy('register').and.returnValue(of({}));
    TestBed.configureTestingModule({
      imports: [RegisterComponent, NoopAnimationsModule],
      providers: [provideI18nTesting('es'), provideRouter([]), { provide: AuthService, useValue: { register } }]
    });
    navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    fixture = TestBed.createComponent(RegisterComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  // AC-005-01
  it('registers a valid user (normalized) and goes to /login', () => {
    fillValid();
    component.form.controls.email.setValue('Ana@Example.com');

    submit();

    expect(register).toHaveBeenCalledOnceWith({ email: 'ana@example.com', fullName: 'Ana Pérez', dni: '30111222', password: 'Clave1234' });
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { registered: '1' } });
  });

  // AC-005-05
  it('does not submit an invalid form and shows the field errors', () => {
    submit();

    expect(register).not.toHaveBeenCalled();
    expect(fieldError('email')).toBe('Ingresá tu email.');
  });

  // AC-005-05
  it('409 EMAIL_ALREADY_EXISTS is shown next to the email field', () => {
    register.and.returnValue(throwError(() => problemResponse(409, 'EMAIL_ALREADY_EXISTS')));
    fillValid();

    submit();

    expect(fieldError('email')).toBe('Ya existe una cuenta registrada con ese email.');
    expect(component.form.controls.email.touched).toBeTrue();
    expect(component.submitting()).toBeFalse();
  });

  // AC-005-05
  it('409 DNI_ALREADY_EXISTS is shown next to the DNI field', () => {
    register.and.returnValue(throwError(() => problemResponse(409, 'DNI_ALREADY_EXISTS')));
    fillValid();

    submit();

    expect(fieldError('dni')).toBe('Ya existe una cuenta registrada con ese DNI.');
  });

  // AC-005-05
  it('400 errors[] are shown on the right field in Spanish, never the raw backend text', () => {
    register.and.returnValue(throwError(() => problemResponse(400, 'VALIDATION_ERROR', [
      { field: 'dni', message: 'must match "^\\d{7,8}$"' },
      { field: 'password', message: 'size must be between 8 and 72' }
    ])));
    fillValid();

    submit();

    expect(fieldError('dni')).toContain('DNI');
    expect(fieldError('password')).toContain('8 y 72');
    expect(root().textContent).not.toContain('must match');
    expect(fieldError('email')).toBeUndefined();
  });

  // AC-005-05
  it('a 400 whose errors[] map to no field shows a general error', () => {
    register.and.returnValue(throwError(() => problemResponse(400, 'VALIDATION_ERROR', [{ field: 'unknown', message: 'x' }])));
    fillValid();

    submit();

    expect(root().querySelector('.hb-form-error[role="alert"]')?.textContent).toContain('Revisá los datos ingresados.');
  });

  // AC-005-07
  it('ignores a second submit while the request is in flight', () => {
    component.submitting.set(true);
    fillValid();

    component.submit();

    expect(register).not.toHaveBeenCalled();
  });
});
