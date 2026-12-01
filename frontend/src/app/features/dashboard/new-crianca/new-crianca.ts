import { UploadService } from '../../../shared/services/upload.service';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { CriancaService } from '../../../shared/services/crianca.service';
import { ToastService } from '../../../shared/services/toast.service';
import { AuthService } from '../../../core/auth/auth.service';
import { RELACAO_RESPONSAVEL_LABELS, RelacaoResponsavel } from '../../../shared/models/crianca.models';

@Component({
  imports: [FormsModule],
  templateUrl: './new-crianca.html',
})
export class NewCriancaComponent {
  private criancaService = inject(CriancaService);
  private router = inject(Router);
  private toast = inject(ToastService);
  auth = inject(AuthService);

  private upload = inject(UploadService);
  fotoUrl = signal<string | undefined>(undefined);
  uploading = signal(false);
  maxDate = new Intl.DateTimeFormat('sv-SE', { timeZone: 'America/Sao_Paulo' }).format(new Date());
  minDate = String(Number(this.maxDate.slice(0, 4)) - 100) + this.maxDate.slice(4);

  selectPhoto(event: Event) {
    const file = (event.target as HTMLInputElement).files?.[0];
    if (!file) return;
    this.uploading.set(true);
    this.upload.upload(file).subscribe({
      next: photo => { this.fotoUrl.set(photo.url); this.uploading.set(false); },
      error: () => { this.toast.error('Não foi possível enviar a foto.'); this.uploading.set(false); },
    });
  }

  nome = signal('');
  dataNascimento = signal('');
  observacoes = signal('');
  relacaoResponsavel = signal<RelacaoResponsavel | ''>('');
  descricaoRelacao = signal('');
  relacoes = Object.entries(RELACAO_RESPONSAVEL_LABELS) as [RelacaoResponsavel, string][];
  loading = signal(false);
  submitted = signal(false);

  close() {
    this.router.navigate(['/home']);
  }

  submit() {
    this.submitted.set(true);
    if (!this.nome().trim()
      || (this.relacaoResponsavel() === 'outro' && !this.descricaoRelacao().trim())) return;
    if (this.uploading() || this.loading()) return;
    const birth = this.dataNascimento();
    if (birth && (!/^\d{4}-\d{2}-\d{2}$/.test(birth) || birth < this.minDate || birth > this.maxDate)) {
      this.toast.error('Informe uma data de nascimento válida, até hoje e com idade de até 100 anos.');
      return;
    }
    this.loading.set(true);
    this.criancaService.create({
      nome: this.nome(),
      fotoUrl: this.fotoUrl(),
      dataNascimento: this.dataNascimento() || undefined,
      observacoes: this.observacoes() || undefined,
      ...(!this.auth.isProfissional() && {
        relacaoResponsavel: this.relacaoResponsavel() || undefined,
        descricaoRelacao: this.relacaoResponsavel() === 'outro'
          ? this.descricaoRelacao() || undefined
          : undefined,
      }),
    }).subscribe({
      next: (c) => this.router.navigate(['/crianca', c.id, 'feed']),
      error: (err) => {
        this.toast.error(err.error?.message ?? 'Erro ao criar criança. Tente novamente.');
        this.loading.set(false);
      },
    });
  }
}
