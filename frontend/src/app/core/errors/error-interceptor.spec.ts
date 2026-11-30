import { HttpClient, HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../auth/auth.service';
import { ToastService } from '../../shared/services/toast.service';
import { errorInterceptor } from './error-interceptor';

describe('API availability handling', () => {
  let client: HttpClient;
  let requests: HttpTestingController;
  const showError = vi.fn();

  beforeEach(() => {
    showError.mockClear();
    TestBed.configureTestingModule({ providers: [
      provideHttpClient(withInterceptors([errorInterceptor])),
      provideHttpClientTesting(),
      { provide: AuthService, useValue: { isLoggedIn: () => false } },
      { provide: ToastService, useValue: { error: showError } },
    ] });
    client = TestBed.inject(HttpClient);
    requests = TestBed.inject(HttpTestingController);
  });

  afterEach(() => requests.verify());

  it('bounds a failed read and surfaces a connection message', () => {
    let failure: HttpErrorResponse | undefined;
    client.get('/api/criancas').subscribe({ error: err => failure = err });
    const request = requests.expectOne('/api/criancas');
    expect(request.request.timeout).toBe(15_000);
    request.error(new ProgressEvent('timeout'));
    expect(failure?.error.message).toContain('Verifique a conexão');
    expect(showError).toHaveBeenCalledOnce();
  });

  it('allows more time for files and never retries a write after a network failure', () => {
    let failure: HttpErrorResponse | undefined;
    client.post('/api/upload', new FormData()).subscribe({ error: err => failure = err });
    const request = requests.expectOne('/api/upload');
    expect(request.request.timeout).toBe(120_000);
    request.flush(null, { status: 504, statusText: 'Gateway Timeout' });
    expect(failure?.error.message).toContain('Não foi possível confirmar');
    requests.expectNone('/api/upload');
  });
});
