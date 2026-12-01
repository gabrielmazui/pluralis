import { ConfirmationService } from '../../../shared/services/confirmation.service';
import { Component, computed, effect, inject, signal, HostListener } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { toObservable, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, filter, firstValueFrom, timer } from 'rxjs';
import { environment } from '../../../../environments/environment.development';
import { CriancaStateService } from '../crianca-state.service';
import { PeiService } from '../../../shared/services/pei.service';
import { AnotacaoPei } from '../../../shared/models/pei.models';
import { PEI_CATALOG, PeiDocument, PeiVersion, Subtopic, Topic } from './pei-document';
import { PeiBlocksComponent } from './pei-blocks';
import { downloadDocument, ExportFormat } from '../../../shared/document-export';
import { DocumentExportButtonComponent } from '../../../shared/components/document-export-button';
import type { PeiProposal, PeiReport, PeiSuggestionPage } from './pei-suggestions';

@Component({
  imports: [FormsModule, RouterLink, DatePipe, PeiBlocksComponent, DocumentExportButtonComponent], templateUrl: './pei.html', styleUrl: './pei.css',
  host: { class: 'flex flex-col flex-1 min-h-0 overflow-y-auto' },
})
export class PeiComponent {
  private readonly confirmation = inject(ConfirmationService);
  private http = inject(HttpClient);
  private state = inject(CriancaStateService);
  private legacy = inject(PeiService);
  child = computed(() => this.state.current());
  catalog = PEI_CATALOG;
  document = signal<PeiDocument>({ version: 0, topics: [] });
  activeKey = signal('');
  active = computed(() => this.document().topics.find(t => t.key === this.activeKey()));
  definition = computed(() => this.catalog.find(t => t.key === this.activeKey()));
  availableTemplates = computed(() => this.catalog.filter(template => !this.document().topics.some(topic => topic.key === template.key)));
  canClearDraft = computed(() => this.document().topics.some(topic => {
    const originalTitle = this.catalog.find(item => item.key === topic.key)?.title ?? 'Novo tópico';
    const hasBlocks = (item: Topic | Subtopic) => item.texts?.some(text => text.trim())
      || item.checks?.some(check => check.label.trim() || check.checked)
      || item.tables?.some(table => table.title.trim() || table.rows.some(row => row.some(cell => cell.trim())));
    return (topic.title.trim() && topic.title.trim() !== originalTitle)
      || Object.values(topic.fields).some(value => value.trim()) || topic.selected.length > 0 || hasBlocks(topic)
      || topic.subtopics?.some(sub => (sub.title.trim() && sub.title.trim() !== 'Novo subtópico') || sub.text.trim() || hasBlocks(sub));
  }));
  loading = signal(true);
  loaded = signal(false);
  busy = signal(false);
  autosaving = signal(false);
  versions = signal<PeiVersion[]>([]);
  versionError = signal('');
  suggestions = signal<PeiSuggestionPage | null>(null);
  suggestionReports = signal<PeiReport[]>([]);
  suggestionError = signal('');
  loadingReports = signal(false);
  queuingSuggestions = signal(false);
  private waitingForSuggestions = signal(false);
  selectedReport = '';
  generatingSuggestions = computed(() => this.queuingSuggestions() || this.waitingForSuggestions() || this.suggestions()?.lotes.some(
    batch => batch.estado === 'pendente' || batch.estado === 'processando',
  ));
  locked = computed(() => this.busy() || !!this.generatingSuggestions());
  private checkingSuggestions = '';
  versionToRemove = signal<PeiVersion | null>(null);
  removeVersionError = signal('');
  private saveFailed = signal(false);
  private inFlight?: Promise<boolean>;
  error = signal('');
  status = signal('');
  topicToRemove = signal<Topic | null>(null);
  oldNotes = signal<AnotacaoPei[]>([]);
  year = new Date().getFullYear();
  semester = new Date().getMonth() < 6 ? 1 : 2;
  private generation = 0;
  dirty = computed(() => JSON.stringify(this.document().topics) !== this.snapshot());
  private snapshot = signal('');
  constructor() {
    toObservable(this.child).pipe(filter(Boolean), distinctUntilChanged((a,b) => a?.id === b?.id), takeUntilDestroyed())
      .subscribe(() => { void this.load(); void this.loadVersions(); });
    effect(onCleanup => {
      this.document();
      if (!this.loaded() || !this.dirty() || this.busy() || this.autosaving() || this.saveFailed()) return;
      const timer = setTimeout(() => void this.flushDraft(), 900);
      onCleanup(() => clearTimeout(timer));
    });
    timer(3500, 3500).pipe(takeUntilDestroyed()).subscribe(() => {
      if (this.loaded() && this.generatingSuggestions()) void this.loadSuggestions();
    });
  }
  private baseUrl() {
    return environment.apiUrl + '/criancas/' + this.child()!.id + '/pei';
  }
  private url() {
    return this.baseUrl() + '?ano=' + this.year + '&semestre=' + this.semester;
  }
  private suggestionsUrl(path = '') {
    return this.baseUrl() + '/sugestoes' + path + '?ano=' + this.year + '&semestre=' + this.semester;
  }

  async loadSuggestions() {
    const url = this.suggestionsUrl();
    if (this.checkingSuggestions === url) return;
    this.checkingSuggestions = url;
    try {
      const result = await firstValueFrom(this.http.get<PeiSuggestionPage>(url));
      if (url === this.suggestionsUrl() && this.checkingSuggestions === url) {
        this.suggestions.set(result);
        this.waitingForSuggestions.set(false);
      }
    } catch {
      if (url === this.suggestionsUrl()) this.suggestionError.set('Não foi possível consultar as sugestões.');
    } finally {
      if (this.checkingSuggestions === url) this.checkingSuggestions = '';
    }
  }

  async deleteAllSuggestions() {
    if (this.locked() || !this.suggestions()?.lotes.length) return;
    const url = this.suggestionsUrl();
    if (!(await this.confirmation.ask('Excluir todas as sugestões de IA deste período? Os textos já aplicados ao PEI serão mantidos.'))) return;
    if (this.locked() || url !== this.suggestionsUrl()) return;

    this.busy.set(true);
    this.suggestionError.set('');
    try {
      await firstValueFrom(this.http.delete(url));
      if (url !== this.suggestionsUrl()) return;
      this.checkingSuggestions = '';
      this.suggestions.update(page => page ? { ...page, lotes: [] } : page);
      this.status.set('Sugestões de IA excluídas');
    } catch {
      this.suggestionError.set('Não foi possível excluir as sugestões de IA.');
    } finally {
      this.busy.set(false);
    }
  }

  async openSuggestionReports(dialog: HTMLDialogElement) {
    this.selectedReport = '';
    this.suggestionError.set('');
    this.loadingReports.set(true);
    this.suggestionReports.set([]);
    dialog.showModal();
    try {
      const result = await firstValueFrom(this.http.get<{ relatorios: PeiReport[] }>(this.baseUrl().replace(/\/pei$/, '/relatorios')));
      const page = this.suggestions();
      const used = new Set(page?.lotes.filter(batch => batch.estado !== 'falhou' && batch.revisao === page.revisaoAtual).map(batch => batch.relatorioId));
      this.suggestionReports.set(result.relatorios.filter(report => report.estado === 'pronto' && !used.has(report.id)));
    } catch { this.suggestionError.set('Não foi possível carregar os relatórios.'); }
    finally { this.loadingReports.set(false); }
  }

  async suggest(dialog: HTMLDialogElement) {
    if (!this.selectedReport || this.locked()) return;
    this.queuingSuggestions.set(true);
    this.suggestionError.set('');
    try {
      if (!(await this.flushDraft())) return;
      await firstValueFrom(this.http.post(this.suggestionsUrl() + '&relatorio=' + this.selectedReport, null));
      this.waitingForSuggestions.set(true);
      dialog.close();
      await this.loadSuggestions();
    } catch (error: any) {
      this.suggestionError.set(error.error?.message || 'Não foi possível solicitar sugestões.');
    } finally { this.queuingSuggestions.set(false); }
  }

  async reviewSuggestion(batch: string, proposal: PeiProposal, accept: boolean) {
    if (this.locked()) return;
    this.busy.set(true);
    this.suggestionError.set('');
    try {
      if (!(await this.flushDraft())) return;
      let document: PeiDocument | null = null;
      let appliedKey = '';
      if (accept) {
        const title = proposal.titulo.trim();
        const text = proposal.texto.trim();
        if (!title || !text) {
          this.suggestionError.set('Preencha o título e o texto para aceitar.');
          return;
        }
        const template = this.suggestionTemplate(proposal);
        if (!template) {
          this.suggestionError.set('Escolha um tópico do modelo para receber este subtópico.');
          return;
        }
        appliedKey = template.key;
        document = structuredClone(this.document());
        const part = structuredClone({ key: crypto.randomUUID(), title, text, checks: proposal.checks, tables: proposal.tables });
        const target = document.topics.find(topic => topic.key === template.key);
        if (target) {
          (target.subtopics ??= []).push(part);
        } else {
          document.topics.push({ key: template.key, title: template.title, enabled: true, fields: {}, selected: [], subtopics: [part] });
        }
      }
      const saved = await firstValueFrom(this.http.post<PeiDocument | null>(this.suggestionsUrl('/' + batch + '/' + proposal.id), { documento: document }));
      if (saved) {
        this.document.set(saved);
        this.snapshot.set(JSON.stringify(saved.topics));
        this.activeKey.set(appliedKey);
      }
      this.suggestions.update(page => page && ({ ...page, lotes: page.lotes.map(item => item.id !== batch ? item : ({
        ...item, propostas: item.propostas.map(current => current.id === proposal.id
          ? { ...current, estado: accept ? 'aceita' : 'recusada' } : current),
      })) }));
    } catch (error: any) {
      this.suggestionError.set(error.error?.message || 'Não foi possível registrar a decisão.');
    } finally { this.busy.set(false); }
  }

  async saveSuggestion(batch: string, proposal: PeiProposal) {
    if (this.locked()) return;
    this.busy.set(true);
    this.suggestionError.set('');
    try {
      const { alvo, titulo, texto, checks, tables, modelo } = proposal;
      await firstValueFrom(this.http.put(this.suggestionsUrl('/' + batch + '/' + proposal.id), { alvo, titulo, texto, checks, tables, modelo }));
      this.status.set('Ajustes da sugestão salvos');
    } catch (error: any) {
      this.suggestionError.set(error.error?.message || 'Não foi possível salvar os ajustes da sugestão.');
    } finally { this.busy.set(false); }
  }

  suggestionTemplate(proposal: PeiProposal) {
    return this.catalog.find(template => template.key === (proposal.modelo || proposal.alvo));
  }
  private async loadVersions() {
    const url = this.baseUrl();
    this.versions.set([]);
    this.versionError.set('');
    try {
      const versions = await firstValueFrom(this.http.get<PeiVersion[]>(url + '/versoes'));
      if (url === this.baseUrl()) this.versions.set(versions);
    } catch {
      if (url === this.baseUrl()) this.versionError.set('Não foi possível consultar as versões salvas.');
    }
  }
  async load() {
    const generation = ++this.generation;
    this.waitingForSuggestions.set(false);
    this.suggestions.set(null);
    this.suggestionError.set('');
    void this.loadSuggestions();
    this.loading.set(true); this.loaded.set(false); this.error.set(''); this.oldNotes.set([]); this.saveFailed.set(false);
    try {
      const result = await firstValueFrom(this.http.get<PeiDocument>(this.url()));
      if (generation !== this.generation) return;
      this.document.set(result);
      if (!this.active()) this.activeKey.set(result.topics[0]?.key ?? '');
      this.loaded.set(true);
      this.snapshot.set(JSON.stringify(result.topics)); this.status.set('');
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
    this.saveFailed.set(false);
  }
  toggle(id: string, checked: boolean) {
    const t = this.active();
    if (!t) return;
    t.selected = checked ? [...t.selected, id] : t.selected.filter(x => x !== id);
    this.edit();
  }
  addTopic(templateKey = '') {
    if (this.locked() || this.document().topics.length >= 50) return;
    const template = this.availableTemplates().find(item => item.key === templateKey);
    const key = template?.key ?? 'personal-' + crypto.randomUUID();
    this.document.update(d => ({
      ...d, topics: [...d.topics, { key, title: template?.title ?? 'Novo tópico', enabled: true, fields: {}, selected: [] }],
    }));
    this.activeKey.set(key);
    this.edit();
  }
  addSubtopic(topic: Topic) {
    (topic.subtopics ??= []).push({ key: crypto.randomUUID(), title: 'Novo subtópico', text: '' });
    this.edit();
  }
  async removeTextField(topic: Topic, key: string) {
    if (topic.fields[key]?.trim() && !(await this.confirmation.ask('Remover o campo e o texto digitado?'))) return;
    delete topic.fields[key];
    topic.hiddenFields = [...(topic.hiddenFields ?? []), key];
    this.edit();
  }
  restoreTextField(topic: Topic, key: string) {
    topic.hiddenFields = topic.hiddenFields?.filter(field => field !== key);
    this.edit();
  }
  async removeSubtopicText(subtopic: Subtopic) {
    if (subtopic.text.trim() && !(await this.confirmation.ask('Remover este texto do subtópico?'))) return;
    subtopic.text = '';
    subtopic.hideText = true;
    this.edit();
  }
  async removeSubtopic(topic: Topic, subtopic: Subtopic) {
    if (!(await this.confirmation.ask('Remover este subtópico do rascunho?'))) return;
    topic.subtopics = topic.subtopics?.filter(item => item.key !== subtopic.key);
    this.edit();
  }
  reset(dialog: HTMLDialogElement) {
    if (this.locked() || !this.canClearDraft()) return;
    this.document.update(d => ({ ...d, topics: [] }));
    this.activeKey.set('');
    this.edit();
    dialog.close();
  }
  askToRemoveTopic(topic: Topic, dialog: HTMLDialogElement) {
    this.topicToRemove.set(topic);
    dialog.showModal();
  }
  removeTopic(dialog: HTMLDialogElement) {
    const topic = this.topicToRemove();
    if (!topic || this.busy()) return;
    const index = this.document().topics.findIndex(item => item.key === topic.key);
    if (index === -1) {
      dialog.close();
      return;
    }
    const topics = this.document().topics.filter(t => t.key !== topic.key);
    this.document.update(d => ({ ...d, topics }));
    if (this.activeKey() === topic.key) this.activeKey.set((topics[index] ?? topics[index - 1])?.key ?? '');
    this.edit();
    dialog.close();
  }
  async period(year: number, semester: number) {
    this.busy.set(true);
    try {
      if (!(await this.flushDraft())) return;
      this.year = Number(year); this.semester = Number(semester);
      await this.load();
    } finally { this.busy.set(false); }
  }
  private async flushDraft(force = false): Promise<boolean> {
    if (this.inFlight && !(await this.inFlight)) return false;
    if (!this.loaded()) return !force;
    if (!this.dirty() && (!force || this.document().version !== 0)) return true;
    if (this.document().topics.some(topic => !topic.title.trim() || topic.subtopics?.some(sub => !sub.title.trim()))) {
      this.error.set('Dê um título a todos os tópicos antes de salvar.');
      this.saveFailed.set(true);
      return false;
    }
    this.autosaving.set(true); this.error.set('');
    const payload = structuredClone(this.document());
    const generation = this.generation;
    this.inFlight = firstValueFrom(this.http.put<PeiDocument>(this.url(), payload)).then(response => {
      if (generation !== this.generation) return false;
      this.document.update(d => ({ ...d, version: response.version }));
      this.snapshot.set(JSON.stringify(payload.topics));
      this.status.set(this.dirty() ? '' : 'Rascunho atualizado');
      return true;
    }).catch(error => {
      if (generation === this.generation) {
        this.error.set(error.error?.message ?? 'Não foi possível atualizar o rascunho.');
        this.saveFailed.set(true);
      }
      return false;
    }).finally(() => { this.inFlight = undefined; this.autosaving.set(false); });
    return this.inFlight;
  }
  retryDraft() { void this.flushDraft(); }

  async save() {
    if (!this.loaded() || this.busy() || !this.document().topics.length) return;
    this.busy.set(true); this.error.set('');
    try {
      if (!(await this.flushDraft(true))) return;
      const path = this.baseUrl() + '/versoes?ano=' + this.year + '&semestre=' + this.semester;
      const version = await firstValueFrom(this.http.post<PeiVersion>(path + '&versao=' + this.document().version, null));
      this.versions.update(versions => [version, ...versions]);
      this.status.set('Versão salva no histórico');
    } catch (e: any) { this.error.set(e.error?.message ?? 'Não foi possível salvar a versão.'); }
    finally { this.busy.set(false); }
  }

  askToRemoveVersion(version: PeiVersion, dialog: HTMLDialogElement) {
    this.versionToRemove.set(version);
    this.removeVersionError.set('');
    dialog.showModal();
  }

  async removeVersion(dialog: HTMLDialogElement) {
    const version = this.versionToRemove();
    if (!version || this.busy()) return;
    this.busy.set(true);
    this.removeVersionError.set('');
    try {
      await firstValueFrom(this.http.delete(this.baseUrl() + '/versoes/' + version.id));
      this.versions.update(items => items.filter(item => item.id !== version.id));
      dialog.close();
      this.status.set('Versão excluída');
    } catch {
      this.removeVersionError.set('Não foi possível excluir a versão. Tente novamente.');
    } finally { this.busy.set(false); }
  }

  async restore(version: PeiVersion) {
    if (this.busy() || !(await this.confirmation.ask('Carregar esta versão no editor e substituir o rascunho desse período?'))) return;
    this.busy.set(true); this.error.set('');
    try {
      if (!(await this.flushDraft())) return;
      const copy = await firstValueFrom(this.http.get<PeiDocument>(this.baseUrl() + '/versoes/' + version.id));
      if (this.year !== version.ano || this.semester !== version.semestre) {
        this.year = version.ano; this.semester = version.semestre;
        await this.load();
        if (!this.loaded()) return;
      }
      this.document.update(d => ({ ...d, topics: copy.topics }));
      this.activeKey.set(copy.topics[0]?.key ?? '');
      this.edit();
      await this.flushDraft();
    } catch (e: any) { this.error.set(e.error?.message ?? 'Não foi possível abrir a versão.'); }
    finally { this.busy.set(false); }
  }

  async download(format: ExportFormat, version?: PeiVersion) {
    if (!this.loaded() || this.busy()) return;
    this.busy.set(true); this.error.set('');
    try {
      const { exportPei } = await import('./pei-flexible-pdf');
      const document = version ? await firstValueFrom(this.http.get<PeiDocument>(this.baseUrl() + '/versoes/' + version.id)) : this.document();
      const year = version?.ano ?? this.year;
      const semester = version?.semestre ?? this.semester;
      const file = await exportPei(document, this.child()?.nome ?? '', year, semester, format);
      downloadDocument(file, 'PEI-' + year + '-' + semester + '.' + format);
    } catch (e: any) { this.error.set(e.message ?? 'Não foi possível exportar o PEI.'); }
    finally { this.busy.set(false); }
  }
  @HostListener('window:beforeunload', ['$event'])
  beforeUnload(event: BeforeUnloadEvent) { if (this.loaded() && this.dirty()) event.preventDefault(); }
  async canLeave() {
    return !this.busy() && (await this.flushDraft() || (await this.confirmation.ask('Há alterações não salvas no PEI. Sair sem salvar?')));
  }
}
