import { Usuario } from '../../../shared/models/auth.models';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { EmailCodeComponent } from '../email-code/email-code';

@Component({
  imports: [FormsModule, RouterLink, EmailCodeComponent],
  templateUrl: './password-reset.html',
})
export class PasswordResetComponent {
  private auth = inject(AuthService);
  step = signal<'email' | 'code' | 'password' | 'done'>('email');
  email = signal('');
  tipoConta = signal<Usuario['tipoUsuario'] | ''>('');
  password = signal('');
  confirmation = signal('');
  busy = signal(false);
  error = signal('');

  request() {
    if (this.busy() || !this.email().trim()) return;
    this.start();
    this.auth.requestPasswordReset(this.email().trim(), this.tipoConta() || undefined).subscribe({
      next: () => { this.step.set('code'); this.busy.set(false); },
      error: err => this.fail(err),
    });
  }

  verify(code: string) {
    if (this.busy()) return;
    this.start();
    this.auth.verifyPasswordReset(this.email().trim(), code, this.tipoConta() || undefined).subscribe({
      next: () => { this.step.set('password'); this.busy.set(false); },
      error: err => this.fail(err),
    });
  }

  confirm() {
    if (this.busy()) return;
    if (this.password().length < 8 || this.password() !== this.confirmation()) {
      this.error.set('As senhas devem coincidir e ter pelo menos 8 caracteres.');
      return;
    }
    this.start();
    this.auth.confirmPasswordReset(this.password(), this.confirmation()).subscribe({
      next: () => {
        this.password.set('');
        this.confirmation.set('');
        this.step.set('done');
        this.busy.set(false);
      },
      error: err => {
        if (err.status === 401) this.step.set('email');
        this.fail(err);
      },
    });
  }

  private start() {
    this.error.set('');
    this.busy.set(true);
  }

  private fail(err: { error?: { message?: string } }) {
    this.error.set(err.error?.message ?? 'Não foi possível concluir. Tente novamente.');
    this.busy.set(false);
  }
}
