import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  if (auth.isLoggedIn()) return true;
  const router = inject(Router);
  if (auth.initialConnectionError()) {
    return router.createUrlTree(['/sem-conexao'], { queryParams: { voltar: state.url } });
  }
  return router.createUrlTree(['/login']);
};
