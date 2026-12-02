import { inject, Injectable, signal, computed } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { catchError, finalize, firstValueFrom, forkJoin, map, Observable, of, shareReplay, switchMap, tap, timeout, TimeoutError } from 'rxjs';
import { ToastService } from '../../shared/services/toast.service';
import { CriancaStateService } from '../../features/crianca/crianca-state.service';
import { environment } from '../../../environments/environment.development';
import { AuthResponse, LoginRequest, RegisterRequest, Usuario } from '../../shared/models/auth.models';
import { isApiUnavailable } from '../errors/api-availability';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private http = inject(HttpClient);
  private router = inject(Router);
  private toast = inject(ToastService);
  private criancaState = inject(CriancaStateService);
  private loggingOut = false;
  private refreshing?: Observable<Usuario>;

  readonly currentUser = signal<Usuario | null>(null);
  readonly initialConnectionError = signal(false);
  readonly isLoggedIn = computed(() => this.currentUser() !== null);
  readonly isProfissional = computed(() => this.currentUser()?.tipoUsuario === 'profissional');

  async initialize() {
    localStorage.removeItem('caa_token');
    localStorage.removeItem('caa_user');
    const { usuario } = await firstValueFrom(forkJoin({
      csrf: this.prepareCsrf().pipe(timeout(5000), catchError(() => of(null))),
      usuario: this.http.get<Usuario>(`${environment.apiUrl}/auth/me`).pipe(
        timeout(5000),
        catchError(err => {
          if (err.status === 401) {
            return this.renewSession().pipe(catchError(refreshError => this.initialSessionFailure(refreshError)));
          }
          return this.initialSessionFailure(err);
        }),
      ),
    }));
    this.currentUser.set(usuario);
  }

  login(req: LoginRequest) {
    return this.prepareCsrf().pipe(
      switchMap(() => this.http.post<AuthResponse>(`${environment.apiUrl}/auth/login`, req)),
      tap(res => {
        if (res.usuario) this.initialConnectionError.set(false);
        this.currentUser.set(res.usuario);
      }),
    );
  }

  register(req: RegisterRequest) {
    return this.prepareCsrf().pipe(
      switchMap(() => this.http.post<AuthResponse>(`${environment.apiUrl}/auth/register`, req)),
      tap(res => this.currentUser.set(res.usuario)),
    );
  }

  verifyLogin(desafioId: string, codigo: string) {
    return this.authPost<AuthResponse>('mfa/verify', { desafioId, codigo }).pipe(
      tap(res => this.currentUser.set(res.usuario)),
    );
  }

  requestMfa() {
    return this.authPost<{ desafioId: string }>('mfa/enable/request', null);
  }

  enableMfa(desafioId: string, codigo: string) {
    return this.authPost<Usuario>('mfa/enable/confirm', { desafioId, codigo }).pipe(
      tap(usuario => this.currentUser.set(usuario)),
    );
  }

  deleteAccount() {
    return this.prepareCsrf().pipe(
      switchMap(() => this.http.delete<void>(`${environment.apiUrl}/auth/account`)),
      tap(() => this.clearSession()),
    );
  }

  requestPasswordReset(email: string, tipoUsuario?: Usuario['tipoUsuario']) {
    return this.authPost<void>('password-reset/request', { email, tipoUsuario });
  }

  verifyPasswordReset(email: string, codigo: string, tipoUsuario?: Usuario['tipoUsuario']) {
    return this.authPost<void>('password-reset/verify', { email, codigo, tipoUsuario });
  }

  confirmPasswordReset(senhaNova: string, confirmarSenha: string) {
    return this.authPost<void>('password-reset/confirm', { senhaNova, confirmarSenha });
  }

  private authPost<T>(path: string, body: unknown) {
    return this.prepareCsrf().pipe(
      switchMap(() => this.http.post<T>(`${environment.apiUrl}/auth/${path}`, body)),
    );
  }

  renewSession(): Observable<Usuario> {
    if (!this.refreshing) {
      this.refreshing = this.prepareCsrf().pipe(
        switchMap(() => this.http.post<AuthResponse>(`${environment.apiUrl}/auth/refresh`, null)),
        timeout(5000),
        map(res => {
          if (!res.usuario) throw new Error('A renovação não devolveu uma sessão');
          return res.usuario;
        }),
        tap(usuario => this.currentUser.set(usuario)),
        finalize(() => { this.refreshing = undefined; }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    }
    return this.refreshing;
  }

  logout() {
    if (this.loggingOut) return;
    this.loggingOut = true;
    const pendingRefresh: Observable<Usuario | null> = this.refreshing ?? of(null);
    pendingRefresh.pipe(
      catchError(() => of(null)),
      switchMap(() => this.prepareCsrf()),
      switchMap(() => this.http.post<void>(`${environment.apiUrl}/auth/logout`, null)),
      timeout(10000),
    ).subscribe({
      next: () => {
        this.loggingOut = false;
        this.clearSession();
      },
      error: (error: { status?: number }) => {
        this.loggingOut = false;
        if (error.status === 401) this.clearSession();
        else this.toast.error('O servidor não confirmou a saída. Tente novamente.');
      },
    });
  }

  private prepareCsrf() {
    return this.http.get<void>(`${environment.apiUrl}/auth/csrf`);
  }

  private initialSessionFailure(error: unknown) {
    this.initialConnectionError.set(isApiUnavailable(error) || error instanceof TimeoutError);
    return of(null);
  }

  clearSession() {
    this.currentUser.set(null);
    this.criancaState.clear();
    this.router.navigate(['/login']);
  }

  refreshUser(partial: Partial<Usuario>) {
    const current = this.currentUser();
    if (!current) return;
    const updated = { ...current, ...partial };
    this.currentUser.set(updated);
  }

}
