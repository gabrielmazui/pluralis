import { ConfirmationService } from '../../../shared/services/confirmation.service';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { TermoPessoal } from '../../../shared/models/glossario.models';
import { GlossarioService } from '../../../shared/services/glossario.service';
import { ToastService } from '../../../shared/services/toast.service';

@Component({
  imports: [FormsModule, RouterLink],
  templateUrl: './glossario-pessoal.html',
  host: { class: 'flex-1 min-h-0 overflow-y-auto' },
})
export class GlossarioPessoalComponent {
  private readonly confirmation = inject(ConfirmationService);
  private service = inject(GlossarioService);
  private toast = inject(ToastService);
  terms = signal<TermoPessoal[]>([]);
  loading = signal(true);
  error = signal(false);
  saving = signal(false);
  editingId = signal<string | undefined>(undefined);
  term = signal('');
  definition = signal('');

  constructor() { this.load(); }

  load() {
    this.loading.set(true);
    this.error.set(false);
    this.service.listPersonal().subscribe({
      next: list => { this.terms.set(list); this.loading.set(false); },
      error: () => { this.error.set(true); this.loading.set(false); },
    });
  }

  edit(item: TermoPessoal) {
    this.editingId.set(item.id);
    this.term.set(item.termo);
    this.definition.set(item.definicao);
  }

  clear() {
    this.editingId.set(undefined);
    this.term.set('');
    this.definition.set('');
  }

  save() {
    const request = { termo: this.term().trim(), definicao: this.definition().trim() };
    if (this.saving() || !request.termo || !request.definicao) return;
    this.saving.set(true);
    this.service.savePersonal(request, this.editingId()).subscribe({
      next: saved => {
        this.terms.update(list => [...list.filter(item => item.id !== saved.id), saved]
          .sort((a, b) => a.termo.localeCompare(b.termo, 'pt-BR')));
        this.clear();
        this.saving.set(false);
        this.toast.success('Termo salvo no seu glossário.');
      },
      error: err => {
        this.saving.set(false);
        this.toast.error(err.error?.message ?? 'Não foi possível salvar o termo.');
      },
    });
  }

  async delete(item: TermoPessoal) {
    if (this.saving() || !(await this.confirmation.ask(`Excluir “${item.termo}” do seu glossário pessoal?`))) return;
    this.saving.set(true);
    this.service.deletePersonal(item.id).subscribe({
      next: () => {
        this.terms.update(list => list.filter(term => term.id !== item.id));
        if (this.editingId() === item.id) this.clear();
        this.saving.set(false);
      },
      error: err => {
        this.saving.set(false);
        this.toast.error(err.error?.message ?? 'Não foi possível excluir o termo.');
      },
    });
  }
}
