import { ApplicationConfig, inject, provideAppInitializer, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { RedirectCommand, Router, provideRouter, withComponentInputBinding, withNavigationErrorHandler } from '@angular/router';
import { routes } from './app.routes';
import { AuthService } from './core/auth/auth.service';
import { isApiUnavailable } from './core/errors/api-availability';
import { errorInterceptor } from './core/errors/error-interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding(), withNavigationErrorHandler(event => {
      if (!isApiUnavailable(event.error)) return;
      const router = inject(Router);
      return new RedirectCommand(router.createUrlTree(['/sem-conexao'], { queryParams: { voltar: event.url } }));
    })),
    provideHttpClient(withInterceptors([errorInterceptor])),
    provideAppInitializer(() => inject(AuthService).initialize()),
  ],
};
