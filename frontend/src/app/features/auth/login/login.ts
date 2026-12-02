import { Usuario } from '../../../shared/models/auth.models';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastComponent } from '../../../shared/components/toast/toast';
import { EmailCodeComponent } from '../email-code/email-code';

@Component({
  imports: [FormsModule, RouterLink, ToastComponent, EmailCodeComponent],
  templateUrl: './login.html',
})
export class LoginComponent {
  private auth = inject(AuthService);
  private router = inject(Router);

  email = signal('');
  senha = signal('');
  lembrarDeMim = signal(false);
  error = signal('');
  loading = signal(false);
  submitted = signal(false);
  tiposConta = signal<Usuario['tipoUsuario'][]>([]);
  desafio = signal<string | null>(null);

  submit(tipoUsuario?: Usuario['tipoUsuario']) {
    if (this.loading()) return;
    this.submitted.set(true);
    if (!this.email().trim() || !this.senha().trim()) return;
    this.error.set('');
    this.loading.set(true);
    this.auth.login({ email: this.email(), senha: this.senha(), lembrarDeMim: this.lembrarDeMim(), tipoUsuario }).subscribe({
      next: response => {
        if (response.tiposConta?.length) {
          this.tiposConta.set(response.tiposConta);
          this.loading.set(false);
          return;
        }
        this.tiposConta.set([]);
        this.senha.set('');
        if (response.desafioId) {
          this.desafio.set(response.desafioId);
          this.loading.set(false);
        } else {
          this.router.navigate(['/home']);
        }
      },
      error: (err) => {
        this.error.set(err.error?.message ?? 'E-mail ou senha inválidos.');
        this.loading.set(false);
      },
    });
  }

  verify(codigo: string) {
    const id = this.desafio();
    if (!id || this.loading()) return;
    this.loading.set(true);
    this.error.set('');
    this.auth.verifyLogin(id, codigo).subscribe({
      next: () => this.router.navigate(['/home']),
      error: err => {
        this.error.set(err.error?.message ?? 'Não foi possível confirmar o código.');
        this.loading.set(false);
      },
    });
  }
}
