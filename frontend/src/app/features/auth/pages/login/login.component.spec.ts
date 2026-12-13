import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../../../../core/auth/auth.service';
import { LoginComponent } from './login.component';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';

describe('LoginComponent', () => {
  let fixture: ComponentFixture<LoginComponent>;
  let component: LoginComponent;
  let login: jasmine.Spy;
  let fetchCurrentUser: jasmine.Spy;
  let navigate: jasmine.Spy;

  beforeEach(() => {
    login = jasmine.createSpy('login').and.returnValue(of({}));
    fetchCurrentUser = jasmine.createSpy('fetchCurrentUser').and.returnValue(of({}));
    TestBed.configureTestingModule({
      imports: [LoginComponent, NoopAnimationsModule],
      providers: [provideI18nTesting('es'), provideRouter([]), { provide: AuthService, useValue: { login, fetchCurrentUser } }]
    });
    navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    fixture = TestBed.createComponent(LoginComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  // AC-005-01
  it('logs in and goes to /accounts', () => {
    component.form.setValue({ email: 'Ana@Example.com', password: 'Clave1234' });

    component.submit();

    expect(login).toHaveBeenCalledOnceWith({ email: 'ana@example.com', password: 'Clave1234' });
    expect(navigate).toHaveBeenCalledWith(['/accounts']);
  });

  // AC-005-05
  it('a 401 shows one generic message that does not reveal whether the email exists', () => {
    login.and.returnValue(throwError(() => new HttpErrorResponse({
      status: 401,
      error: { type: 'about:blank', title: 'x', status: 401, detail: 'Bad credentials for ana', errorCode: 'UNAUTHORIZED' }
    })));
    component.form.setValue({ email: 'ana@example.com', password: 'mala' });

    component.submit();
    fixture.detectChanges();

    const alert = (fixture.nativeElement as HTMLElement).querySelector('.hb-form-error[role="alert"]');
    expect(alert?.textContent).toContain('El email o la contraseña son incorrectos.');
    expect(alert?.textContent).not.toContain('Bad credentials');
    expect(component.submitting()).toBeFalse();
    expect(navigate).not.toHaveBeenCalled();
  });

  // AC-005-07
  it('ignores a second submit while the request is in flight', () => {
    component.submitting.set(true);
    component.form.setValue({ email: 'ana@example.com', password: 'Clave1234' });

    component.submit();

    expect(login).not.toHaveBeenCalled();
  });
});
