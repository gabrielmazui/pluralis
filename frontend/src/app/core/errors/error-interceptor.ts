import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { ToastService } from '../../shared/services/toast.service';
import { isApiUnavailable } from './api-availability';

const API_TIMEOUT_MS = 15_000;
const FILE_TIMEOUT_MS = 120_000;

export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  if (!req.url.startsWith('/api/')) return next(req);

  const auth = inject(AuthService);
  const toast = inject(ToastService);
  const transfersFile = req.body instanceof FormData || req.responseType === 'blob' || req.responseType === 'arraybuffer';
  const request = req.timeout == null
    ? req.clone({ timeout: transfersFile ? FILE_TIMEOUT_MS : API_TIMEOUT_MS })
    : req;
  return next(request).pipe(
    catchError(err => {
      if (err.status === 401 && auth.isLoggedIn() && !req.url.startsWith('/api/auth/')) {
        return auth.renewSession().pipe(
          catchError(refreshError => {
            if (refreshError.status === 401) auth.clearSession();
            return throwError(() => refreshError);
          }),
          switchMap(() => next(request)),
        );
      }
      return throwError(() => err);
    }),
    catchError(err => {
      if (isApiUnavailable(err)) {
        const reading = ['GET', 'HEAD', 'OPTIONS'].includes(req.method);
        const message = reading
          ? 'Não foi possível carregar os dados. Verifique a conexão e tente novamente.'
          : 'Não foi possível confirmar o envio. Confira se a alteração foi salva antes de tentar novamente.';
        toast.error(message);
        return throwError(() => new HttpErrorResponse({
          status: err.status, statusText: err.statusText, url: err.url ?? undefined,
          headers: err.headers, error: { message },
        }));
      }
      if (err.status >= 500) {
        toast.error('Erro inesperado. Tente novamente.');
      }
      return throwError(() => err);
    }),
  );
};
