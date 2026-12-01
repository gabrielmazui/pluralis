import { ConfirmationService } from '../../../shared/services/confirmation.service';
import { Component, inject, signal, computed } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { toObservable, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, filter } from 'rxjs';
import { Termo, TermoPessoal } from '../../../shared/models/glossario.models';
import { canModerateContent } from '../../../shared/models/crianca.models';
import { GlossarioService } from '../../../shared/services/glossario.service';
import { AuthService } from '../../../core/auth/auth.service';
import { CriancaStateService } from '../crianca-state.service';
import { NewTermoComponent } from './new-termo/new-termo';
import { EmptyStateComponent } from '../../../shared/components/empty-state/empty-state';
import { LoadingSpinnerComponent } from '../../../shared/components/loading-spinner/loading-spinner';
import { RelativeTimePipe } from '../../../shared/components/relative-time.pipe';
import { ToastService } from '../../../shared/services/toast.service';
import { RouterLink } from '@angular/router';

@Component({
  imports: [FormsModule, RouterLink, NewTermoComponent, EmptyStateComponent, LoadingSpinnerComponent, RelativeTimePipe],
  templateUrl: './glossario.html',
  host: { class: 'flex flex-col flex-1 min-h-0 overflow-y-auto' },
})
export class GlossarioComponent {
  private readonly confirmation = inject(ConfirmationService);
  private glossarioService = inject(GlossarioService);
  auth = inject(AuthService);
  private state = inject(CriancaStateService);
  private toast = inject(ToastService);

  crianca = this.state.current;
  criancaId = computed(() => this.crianca()?.id ?? '');
  criancaNome = computed(() => this.crianca()?.nome ?? '');

  termos = signal<Termo[]>([]);
  loading = signal(true);
  loadError = signal(false);
  showModal = signal(false);
  search = signal('');
  author = signal('');
  selectedTerm = signal<Termo | null>(null);
  editingTerm = signal<Termo | null>(null);
  recentlySavedId = signal<string | null>(null);

  authorOptions = computed(() => {
    const names = new Map<string, string>();
    for (const term of this.termos()) names.set(this.authorKey(term), term.criadoPorNome);
    return [...names].sort((a, b) => a[1].localeCompare(b[1], 'pt-BR'));
  });
  visibleTerms = computed(() => this.termos().filter(t =>
    (!this.author() || this.authorKey(t) === this.author()) && this.matchesSearch(t)));

  showImport = signal(false);
  importLoading = signal(false);
  importError = signal(false);
  importing = signal(false);
  personal = signal<TermoPessoal[]>([]);
  selectedIds = signal(new Set<string>());
  readonly importLimit = 500;

  global = computed(() =>
    this.visibleTerms().filter(t => t.global)
  );
  especificos = computed(() =>
    this.visibleTerms().filter(t => !t.global)
  );

  constructor() {
    toObservable(this.criancaId).pipe(
      distinctUntilChanged(),
      filter(id => !!id),
      takeUntilDestroyed(),
    ).subscribe(id => {
      this.termos.set([]);
      this.selectedTerm.set(null);
      this.editingTerm.set(null);
      this.showModal.set(false);
      this.showImport.set(false);
      this.author.set('');
      this.loadTerms(id);
    });
  }

  loadTerms(id = this.criancaId()) {
    if (!id) return;
    this.loading.set(true);
    this.loadError.set(false);
    this.glossarioService.list(id).subscribe({
      next: list => {
        if (id !== this.criancaId()) return;
        this.termos.set(list);
        this.loading.set(false);
      },
      error: () => {
        if (id !== this.criancaId()) return;
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  openImport() {
    this.showImport.set(true);
    this.importLoading.set(true);
    this.importError.set(false);
    this.selectedIds.set(new Set());
    this.glossarioService.listPersonal().subscribe({
      next: items => { this.personal.set(items); this.importLoading.set(false); },
      error: () => { this.importError.set(true); this.importLoading.set(false); },
    });
  }

  toggleImport(id: string, checked: boolean) {
    this.selectedIds.update(ids => {
      const next = new Set(ids);
      if (checked && next.size < this.importLimit) next.add(id);
      if (!checked) next.delete(id);
      return next;
    });
  }

  selectAll() {
    this.selectedIds.set(new Set(this.personal().slice(0, this.importLimit).map(item => item.id)));
  }

  clearSelection() {
    this.selectedIds.set(new Set());
  }

  importSelected() {
    const id = this.criancaId();
    const selection = [...this.selectedIds()];
    if (!id || !selection.length || this.importing()) return;
    this.importing.set(true);
    this.glossarioService.importPersonal(id, selection).subscribe({
      next: ({ adicionados, ignorados }) => {
        this.importing.set(false);
        if (id !== this.criancaId()) return;
        this.showImport.set(false);
        this.search.set('');
        this.author.set('');
        this.loadTerms(id);
        if (adicionados > 0) {
          this.toast.success(`${adicionados} ${adicionados === 1 ? 'termo copiado' : 'termos copiados'}.`);
        }
        if (ignorados > 0) this.toast.show('Os termos que já existiam foram mantidos.');
      },
      error: err => {
        this.importing.set(false);
        this.toast.error(err.error?.message ?? 'Não foi possível copiar os termos.');
      },
    });
  }

  onSaved(t: Termo) {
    const wasEditing = !!this.editingTerm();
    this.termos.update(prev => [...prev.filter(item => item.id !== t.id), t]
      .sort((a, b) => a.termo.localeCompare(b.termo)));
    this.showModal.set(false);
    this.editingTerm.set(null);
    this.selectedTerm.set(null);
    this.search.set('');
    this.author.set('');
    this.recentlySavedId.set(t.id);
    this.toast.success(wasEditing ? 'Alterações salvas.' : 'Termo adicionado ao glossário.');
    window.setTimeout(() => {
      if (this.recentlySavedId() === t.id) this.recentlySavedId.set(null);
    }, 2600);
  }

  openNewTerm() {
    this.editingTerm.set(null);
    this.selectedTerm.set(null);
    this.showModal.set(true);
  }

  edit(term: Termo) {
    this.selectedTerm.set(null);
    this.editingTerm.set(term);
  }

  canDelete(term: Termo) {
    return this.auth.isProfissional() && !term.global
      && canModerateContent(this.crianca(), term.criadoPorId, this.auth.currentUser()?.id);
  }

  async delete(term: Termo) {
    if (!this.canDelete(term)) return;
    if (!(await this.confirmation.ask(`Excluir o termo “${term.termo}”?`))) return;
    this.glossarioService.delete(this.criancaId(), term.id).subscribe({
      next: () => {
        this.termos.update(items => items.filter(item => item.id !== term.id));
        if (!this.authorOptions().some(([key]) => key === this.author())) this.author.set('');
        this.selectedTerm.set(null);
        this.toast.success('Termo excluído.');
      },
      error: (err) => this.toast.error(err.error?.message ?? 'Não foi possível excluir o termo.'),
    });
  }

  private authorKey(term: Termo) {
    return term.global ? 'geral' : (term.criadoPorId ?? 'removido');
  }

  private matchesSearch(term: Termo) {
    const query = this.search().trim().toLocaleLowerCase('pt-BR');
    return !query || `${term.termo} ${term.definicao}`.toLocaleLowerCase('pt-BR').includes(query);
  }
}
