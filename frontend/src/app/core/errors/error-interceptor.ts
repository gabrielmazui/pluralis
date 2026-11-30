import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { ToastService } from '../../shared/services/toast.service';

export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const toast = inject(ToastService);
  return next(req).pipe(
    catchError(err => {
      if (err.status === 401) {
        if (auth.isLoggedIn() && req.url.startsWith('/api/') && !req.url.includes('/auth/')) {
          return auth.renewSession().pipe(
            catchError(refreshError => {
              if (refreshError.status === 401) auth.clearSession();
              return throwError(() => refreshError);
            }),
            switchMap(() => next(req)),
          );
        }
      } else if (err.status >= 500) {
        toast.error('Erro inesperado. Tente novamente.');
      }
      return throwError(() => err);
    }),
  );
};
