import { Component, inject, signal, computed } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastComponent } from '../../../shared/components/toast/toast';
import { ESPECIALIDADES_PROFISSIONAIS } from '../../../shared/models/auth.models';
import { EmailCodeComponent } from '../email-code/email-code';

@Component({
  imports: [FormsModule, RouterLink, ToastComponent, EmailCodeComponent],
  templateUrl: './register.html',
})
export class RegisterComponent {
  private auth = inject(AuthService);
  private router = inject(Router);

  nome = signal('');
  email = signal('');
  senha = signal('');
  confirmarSenha = signal('');
  doisFatores = signal(false);
  desafio = signal<string | null>(null);
  tipoUsuario = signal<'profissional' | 'responsavel'>('responsavel');
  especialidadeSelecionada = signal('');
  outraEspecialidade = signal('');
  registroProfissional = signal('');
  error = signal('');
  loading = signal(false);
  submitted = signal(false);

  isProfissional = computed(() => this.tipoUsuario() === 'profissional');
  especialidades = ESPECIALIDADES_PROFISSIONAIS;

  especialidade = computed(() => this.especialidadeSelecionada() === 'outro'
    ? this.outraEspecialidade().trim()
    : this.especialidadeSelecionada());

  submit() {
    this.submitted.set(true);
    if (!this.nome().trim() || !this.email().trim() || this.senha().length < 8
      || this.senha() !== this.confirmarSenha()
      || (this.isProfissional() && !this.especialidade())) return;
    this.error.set('');
    this.loading.set(true);
    const req = {
      nome: this.nome(),
      email: this.email(),
      senha: this.senha(),
      confirmarSenha: this.confirmarSenha(),
      doisFatores: this.doisFatores(),
      tipoUsuario: this.tipoUsuario(),
      ...(this.isProfissional() && {
        especialidade: this.especialidade(),
        registroProfissional: this.registroProfissional() || undefined,
      }),
    };
    this.auth.register(req).subscribe({
      next: response => {
        if (response.desafioId) {
          this.desafio.set(response.desafioId);
          this.senha.set('');
          this.confirmarSenha.set('');
          this.loading.set(false);
        } else {
          this.router.navigate(['/home']);
        }
      },
      error: (err) => {
        this.error.set(err.error?.message ?? 'Erro ao criar conta. Tente novamente.');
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
        this.error.set(err.error?.message ?? 'Não foi possível confirmar seu e-mail.');
        this.loading.set(false);
      },
    });
  }
}
