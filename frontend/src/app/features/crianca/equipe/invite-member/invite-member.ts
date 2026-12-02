import { Component, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Membro, Papel } from '../../../../shared/models/crianca.models';
import { CriancaService } from '../../../../shared/services/crianca.service';
import { ToastService } from '../../../../shared/services/toast.service';

@Component({
  selector: 'app-invite-member',
  imports: [FormsModule],
  templateUrl: './invite-member.html',
})
export class InviteMemberComponent {
  criancaId = input.required<string>();
  created = output<Membro>();
  close = output<void>();

  private criancaService = inject(CriancaService);
  private toast = inject(ToastService);

  email = signal('');
  loading = signal(false);
  escolherPapel = signal(false);
  papel = signal<Papel | ''>('');

  changeEmail(email: string) {
    this.email.set(email);
    this.escolherPapel.set(false);
    this.papel.set('');
  }

  submit() {
    if (!this.email().trim() || this.loading() || (this.escolherPapel() && !this.papel())) return;
    this.loading.set(true);
    this.criancaService.addMember(this.criancaId(), { email: this.email().trim(), papel: this.papel() || undefined }).subscribe({
      next: member => { this.loading.set(false); this.created.emit(member); },
      error: err => {
        this.loading.set(false);
        if (err.status === 422) this.escolherPapel.set(true);
        else this.toast.error(err.error?.message ?? 'Não foi possível enviar o convite.');
      },
    });
  }
}
