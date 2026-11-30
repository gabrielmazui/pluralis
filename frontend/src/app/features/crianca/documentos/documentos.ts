import { DatePipe } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { EMPTY, catchError, distinctUntilChanged, exhaustMap, filter, firstValueFrom, map, switchMap, timer } from 'rxjs';
import { environment } from '../../../../environments/environment.development';
import { CriancaStateService } from '../crianca-state.service';
import { EmptyStateComponent } from '../../../shared/components/empty-state/empty-state';
import { LoadingSpinnerComponent } from '../../../shared/components/loading-spinner/loading-spinner';
import type { Relatorio } from './relatorio-pdf';
import { downloadDocument, ExportFormat } from '../../../shared/document-export';
import { DocumentExportButtonComponent } from '../../../shared/components/document-export-button';

interface Resumo {
  id: string;
  meses: number;
  inicio: string;
  fim: string;
  expiraEm: string;
  estado: 'pendente' | 'processando' | 'pronto' | 'falhou';
  erro: string | null;
  criadoPor: string;
}

interface Listagem {
  podeGerar: boolean;
  iaDisponivel: boolean;
  retencaoDias: number;
  relatorios: Resumo[];
}

@Component({
  imports: [DatePipe, FormsModule, RouterLink, EmptyStateComponent, LoadingSpinnerComponent, DocumentExportButtonComponent],
  templateUrl: './documentos.html',
  styleUrl: './documentos.css',
  host: { class: 'flex flex-col flex-1 min-h-0 overflow-y-auto' },
})
export class DocumentosComponent {
  private http = inject(HttpClient);
  private state = inject(CriancaStateService);
  child = computed(() => this.state.current());
  private url = computed(() => {
    const id = this.child()?.id;
    return id ? `${environment.apiUrl}/criancas/${id}/relatorios` : '';
  });
  private refreshCounter = signal(0);
  private request = computed(() => ({ url: this.url(), revision: this.refreshCounter() }));
  private listingData = signal<{ url: string; data: Listagem } | null>(null);
  listing = computed(() => {
    const current = this.listingData();
    return current?.url === this.url() ? current.data : null;
  });
  busy = signal(false);
  private requestingReport = signal(false);
  private pendingReport = signal<{ url: string; id: string } | null>(null);
  error = signal('');
  deleteTarget = signal<{ report: Resumo; url: string } | null>(null);
  deleteError = signal('');
  status = signal('');
  months = 1;
  useAi = true;
  private activeReport = computed(() => this.listing()?.relatorios.find(report => (
    report.estado === 'pendente' || report.estado === 'processando'
  )));
  generationStage = computed(() => {
    if (this.activeReport()?.estado === 'processando') return 'Preparando o relatório';
    if (this.activeReport()?.estado === 'pendente' || this.pendingReport()?.url === this.url()) return 'Na fila de geração';
    return this.requestingReport() ? 'Enviando o pedido' : '';
  });
  states: Record<Resumo['estado'], string> = {
    pendente: 'Aguardando geração', processando: 'Gerando relatório', pronto: 'Disponível', falhou: 'Falha na geração',
  };

  constructor() {
    toObservable(this.request).pipe(
      distinctUntilChanged((a, b) => a.url === b.url && a.revision === b.revision),
      switchMap(({ url }) => {
        if (!url) return EMPTY;
        return timer(0, 3500).pipe(
          filter(tick => tick % 9 === 0 || !this.listing() || !!this.generationStage()),
          exhaustMap(() => this.http.get<Listagem>(url).pipe(catchError(() => {
            this.error.set('Não foi possível consultar os relatórios.');
            return EMPTY;
          }), map(data => ({ url, data })))),
        );
      }),
      takeUntilDestroyed(),
    ).subscribe(listing => {
      this.listingData.set(listing);
      const pending = this.pendingReport();
      if (pending?.url === listing.url) {
        this.pendingReport.set(null);
      }
    });
  }

  refresh() {
    this.error.set('');
    this.refreshCounter.update(value => value + 1);
  }

  async generate() {
    if (this.generationStage()) return;
    await this.run(async url => {
      this.requestingReport.set(true);
      try {
        const report = await firstValueFrom(this.http.post<{ id: string }>(url, {
          meses: this.months, usarIa: this.useAi && this.listing()?.iaDisponivel,
        }));
        this.pendingReport.set({ url, id: report.id });
        this.refresh();
      } finally {
        this.requestingReport.set(false);
      }
    }, 'Não foi possível solicitar o relatório.');
  }

  askToRemove(report: Resumo, dialog: HTMLDialogElement) {
    const url = this.url();
    if (this.busy() || !url) return;
    this.deleteError.set('');
    this.status.set('');
    this.deleteTarget.set({ report, url });
    dialog.showModal();
  }

  async remove(dialog: HTMLDialogElement) {
    const target = this.deleteTarget();
    if (!target) return;
    if (target.url !== this.url()) {
      dialog.close();
      return;
    }
    await this.run(async url => {
      await firstValueFrom(this.http.delete(url + '/' + target.report.id));
      const current = this.listingData();
      if (current?.url === url) {
        const data = current.data;
        this.listingData.set({ url, data: { ...data, relatorios: data.relatorios.filter(item => item.id !== target.report.id) } });
      }
      if (this.pendingReport()?.id === target.report.id) this.pendingReport.set(null);
      dialog.close();
      this.status.set('Relatório excluído.');
      this.refresh();
    }, 'Não foi possível excluir o relatório.', this.deleteError);
  }

  async download(report: Resumo, format: ExportFormat) {
    const child = this.child()?.nome ?? '';
    await this.run(async url => {
      const detail = await firstValueFrom(this.http.get<Relatorio>(url + '/' + report.id));
      const { exportReport } = await import('./relatorio-pdf');
      downloadDocument(await exportReport(detail, child, format), 'relatorio-' + report.fim.slice(0, 10) + '.' + format);
    }, 'Não foi possível baixar o relatório.');
  }

  private async run(action: (url: string) => Promise<void>, fallback: string, feedback = this.error) {
    if (this.busy() || !this.url()) return;
    this.busy.set(true);
    feedback.set('');
    try {
      await action(this.url());
    } catch (error) {
      feedback.set(error instanceof HttpErrorResponse ? error.error?.message || fallback : fallback);
    } finally {
      this.busy.set(false);
    }
  }
}
