import { inject, Injectable, signal, computed } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { catchError, firstValueFrom, forkJoin, of, switchMap, tap, timeout } from 'rxjs';
import { ToastService } from '../../shared/services/toast.service';
import { CriancaStateService } from '../../features/crianca/crianca-state.service';
import { environment } from '../../../environments/environment.development';
import { AuthResponse, LoginRequest, RegisterRequest, Usuario } from '../../shared/models/auth.models';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private http = inject(HttpClient);
  private router = inject(Router);
  private toast = inject(ToastService);
  private criancaState = inject(CriancaStateService);
  private loggingOut = false;

  readonly currentUser = signal<Usuario | null>(null);
  readonly isLoggedIn = computed(() => this.currentUser() !== null);
  readonly isProfissional = computed(() => this.currentUser()?.tipoUsuario === 'profissional');

  async initialize() {
    localStorage.removeItem('caa_token');
    localStorage.removeItem('caa_user');
    const { usuario } = await firstValueFrom(forkJoin({
      csrf: this.prepareCsrf().pipe(timeout(5000), catchError(() => of(null))),
      usuario: this.http.get<Usuario>(`${environment.apiUrl}/auth/me`).pipe(
        timeout(5000), catchError(() => of(null)),
      ),
    }));
    this.currentUser.set(usuario);
  }

  login(req: LoginRequest) {
    return this.prepareCsrf().pipe(
      switchMap(() => this.http.post<AuthResponse>(`${environment.apiUrl}/auth/login`, req)),
      tap(res => this.currentUser.set(res.usuario)),
    );
  }

  register(req: RegisterRequest) {
    return this.prepareCsrf().pipe(
      switchMap(() => this.http.post<AuthResponse>(`${environment.apiUrl}/auth/register`, req)),
      tap(res => this.currentUser.set(res.usuario)),
    );
  }

  logout() {
    if (this.loggingOut) return;
    this.loggingOut = true;
    this.prepareCsrf().pipe(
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
