import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { TransfersService } from '../../services/transfers.service';
import { TransferListComponent } from './transfer-list.component';

describe('TransferListComponent', () => {
  let fixture: ComponentFixture<TransferListComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TransferListComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: TransfersService, useValue: { list: () => of({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }) } }
      ]
    });
    fixture = TestBed.createComponent(TransferListComponent);
    fixture.detectChanges();
  });

  // AC-013-01
  it('has a "Nueva transferencia" button to /transfers/new (the way to it on mobile)', () => {
    const link = (fixture.nativeElement as HTMLElement).querySelector('.hb-page-header a');

    expect(link?.getAttribute('href')).toBe('/transfers/new');
    expect(link?.textContent).toContain('Nueva transferencia');
  });
});
