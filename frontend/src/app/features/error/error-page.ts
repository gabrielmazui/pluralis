import { Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';

@Component({
  selector: 'app-error-page',
  imports: [RouterLink],
  templateUrl: './error-page.html',
  styleUrl: './error-page.css',
})
export class ErrorPageComponent {
  private auth = inject(AuthService);
  readonly offline = input(false);
  readonly voltar = input<string>();

  readonly homePath = computed(() => this.auth.isLoggedIn() ? '/home' : '/login');
  readonly homeLabel = computed(() => this.auth.isLoggedIn() ? 'Voltar ao início' : 'Ir para o login');

  retry() {
    let target: URL;
    try {
      target = new URL(this.voltar() || this.homePath(), window.location.origin);
    } catch {
      window.location.assign(this.homePath());
      return;
    }
    window.location.assign(target.origin === window.location.origin && target.pathname !== '/sem-conexao'
      ? target.href : this.homePath());
  }
}
