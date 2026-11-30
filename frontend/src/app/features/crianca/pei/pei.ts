import { Component, computed, inject, signal, HostListener } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { toObservable, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, filter, firstValueFrom } from 'rxjs';
import { environment } from '../../../../environments/environment.development';
import { CriancaStateService } from '../crianca-state.service';
import { PeiService } from '../../../shared/services/pei.service';
import { AnotacaoPei } from '../../../shared/models/pei.models';
import { PEI_CATALOG, emptyTopics, PeiDocument } from './pei-document';

@Component({
  imports: [FormsModule, RouterLink], templateUrl: './pei.html', styleUrl: './pei.css',
  host: { class: 'flex flex-col flex-1 min-h-0 overflow-y-auto' },
})
export class PeiComponent {
  private http = inject(HttpClient);
  private state = inject(CriancaStateService);
  private legacy = inject(PeiService);
  child = computed(() => this.state.current());
  catalog = PEI_CATALOG;
  document = signal<PeiDocument>({ version: 0, topics: emptyTopics() });
  activeKey = signal('identificacao');
  active = computed(() => this.document().topics.find(t => t.key === this.activeKey()));
  definition = computed(() => this.catalog.find(t => t.key === this.activeKey()));
  loading = signal(true);
  loaded = signal(false);
  busy = signal(false);
  error = signal('');
  status = signal('');
  oldNotes = signal<AnotacaoPei[]>([]);
  showOld = signal(false);
  year = new Date().getFullYear();
  semester = new Date().getMonth() < 6 ? 1 : 2;
  private generation = 0;
  dirty = computed(() => JSON.stringify(this.document().topics) !== this.snapshot());
  private snapshot = signal('');
  constructor() {
    toObservable(this.child).pipe(filter(Boolean), distinctUntilChanged((a,b) => a?.id === b?.id), takeUntilDestroyed())
      .subscribe(() => this.load());
  }
  private url() {
    return environment.apiUrl + '/criancas/' + this.child()!.id + '/pei?ano=' + this.year + '&semestre=' + this.semester;
  }
  async load() {
    const generation = ++this.generation;
    this.loading.set(true); this.loaded.set(false); this.error.set(''); this.oldNotes.set([]);
    try {
      const result = await firstValueFrom(this.http.get<PeiDocument>(this.url()));
      if (generation !== this.generation) return;
      const initial = result.version === 0 && result.topics.length === 0;
      const topics = initial ? emptyTopics() : result.topics;
      if (initial) {
        topics[0].fields['nome'] = this.child()?.nome ?? '';
        const birth = this.child()?.dataNascimento;
        if (birth) topics[0].fields['nascimento'] = birth.split('-').reverse().join('/');
      }
      this.document.set({ version: result.version, topics });
      if (!this.active()) this.activeKey.set(topics[0]?.key ?? '');
      this.loaded.set(true);
      this.snapshot.set(JSON.stringify(topics)); this.status.set('');
      this.legacy.list(this.child()!.id, this.year, this.semester as 1 | 2).subscribe({
        next: notes => { if (generation === this.generation) this.oldNotes.set(notes); },
        error: () => { if (generation === this.generation) this.error.set('O PEI carregou, mas não foi possível consultar os textos anteriores.'); },
      });
    } catch { if (generation === this.generation) this.error.set('Não foi possível carregar o PEI. Tente novamente.'); }
    finally { if (generation === this.generation) this.loading.set(false); }
  }
  edit() {
    this.document.update(d => ({ ...d, topics: [...d.topics] }));
    this.status.set('');
  }
  toggle(id: string, checked: boolean) {
    const t = this.active();
    if (!t) return;
    t.selected = checked ? [...t.selected, id] : t.selected.filter(x => x !== id);
    this.edit();
  }
  addTopic() {
    if (this.document().topics.length >= 50) return;
    const key = 'personal-' + crypto.randomUUID();
    this.document.update(d => ({
      ...d, topics: [...d.topics, { key, title: 'Novo tópico', enabled: true, fields: {}, selected: [] }],
    }));
    this.activeKey.set(key);
    this.status.set('');
  }
  removeTopic() {
    const topic = this.active();
    if (!topic || !confirm('Remover este tópico do seu PEI?')) return;
    const index = this.document().topics.indexOf(topic);
    const topics = this.document().topics.filter(t => t.key !== topic.key);
    this.document.update(d => ({ ...d, topics }));
    this.activeKey.set((topics[index] ?? topics[index - 1])?.key ?? '');
    this.status.set('');
  }
  period(year: number, semester: number) {
    if (this.dirty() && !confirm('Há alterações não salvas. Descartá-las e trocar o período?')) return;
    this.year = Number(year); this.semester = Number(semester); this.load();
  }
  async save(): Promise<boolean> {
    if (!this.loaded() || this.busy()) return false;
    if (this.document().topics.some(topic => !topic.title.trim())) {
      this.error.set('Dê um título a todos os tópicos antes de salvar.');
      return false;
    }
    this.busy.set(true); this.error.set('');
    const payload = structuredClone(this.document());
    try {
      const response = await firstValueFrom(this.http.put<PeiDocument>(this.url(), payload));
      this.document.set(response); this.snapshot.set(JSON.stringify(response.topics));
      this.status.set('Alterações salvas'); return true;
    } catch (e: any) {
      this.error.set(e.error?.message ?? 'Não foi possível salvar. Seu texto continua aqui.');
      return false;
    } finally { this.busy.set(false); }
  }
  async download() {
    if (!this.loaded() || this.busy()) return;
    this.busy.set(true); this.error.set('');
    try {
      const { generateFlexiblePeiPdf } = await import('./pei-flexible-pdf');
      const { downloadPdf } = await import('../../../shared/document-pdf');
      const bytes = await generateFlexiblePeiPdf(this.document(), this.child()?.nome ?? '', this.year, this.semester);
      this.busy.set(false);
      if (this.dirty() && !(await this.save())) return;
      downloadPdf(bytes, 'PEI-' + this.year + '-' + this.semester + '.pdf');
    } catch (e: any) { this.error.set(e.message ?? 'Não foi possível gerar o PDF.'); }
    finally { this.busy.set(false); }
  }
  @HostListener('window:beforeunload', ['$event'])
  beforeUnload(event: BeforeUnloadEvent) { if (this.loaded() && this.dirty()) event.preventDefault(); }
  canLeave() { return !this.busy() && (!this.loaded() || !this.dirty() || confirm('Há alterações não salvas no PEI. Sair sem salvar?')); }
}
